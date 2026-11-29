package kz.rm.inventory;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.iam.WarehouseStaffScopeService;
import kz.rm.inventory.dto.StockBalanceDto;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import static kz.rm.inventory.InventorySignalEvaluator.*;

/**
 * Manual PostgreSQL I01 qualification, default OFF. No worker, transport,
 * public endpoint or production permission. Native unit is an explicit owner
 * declaration for a NEW SKU, not a verified conversion or historical backfill.
 */
@Service
@ConditionalOnProperty(name="rm.inventory.i01-qualification.enabled",havingValue="true")
class InventorySignalService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    InventorySignalService(JdbcTemplate jdbc,TenantAuthorization authorization,WarehouseStaffScopeService scopes){
        this.jdbc=jdbc;this.authorization=authorization;this.scopes=scopes;
    }
    private record Revision(long version,boolean enabled,Policy policy) {}
    record Snapshot(long policyRevision,long sourceVersion,long transitionRevision,Severity severity,
                    Quality quality,BigDecimal available,UUID newTransition) {}

    @Transactional
    public Basis declareNewSkuBasis(VerifiedActor owner,UUID tenant,UUID item,String unitCode){
        UUID actor=actor(owner);
        authorization.requireForCommand(actor,tenant,DomainPermission.TENANT_RBAC_MANAGE);
        if(unitCode==null||!unitCode.matches("[A-Z][A-Z0-9_]{0,31}"))
            throw new IllegalArgumentException("I01_INVALID_UNIT_CODE");
        var basis=new Basis(tenant,item,unitCode,1);
        // Item-exclusive lock fences existing StockEligibility item SHARE admissions.
        String kind=jdbc.query("SELECT kind FROM crm.cat_item WHERE tenant_id=? AND id=? AND state<>'ARCHIVED' FOR UPDATE",
            rs->rs.next()?rs.getString(1):null,tenant,item);
        if(!"PRODUCT".equals(kind))throw new SecurityException("I01_ITEM_DENIED");
        Basis current=basis(tenant,item);
        if(current!=null){
            if(!current.equals(basis))throw new IllegalStateException("I01_UNIT_IMMUTABLE");
            owner.userId();
            return current;
        }
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM crm.inv_stock_balance WHERE tenant_id=? AND item_id=?)
                OR EXISTS(SELECT 1 FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?)
            """,Boolean.class,tenant,item,tenant,item)))
            throw new IllegalStateException("I01_EXISTING_QUANTITY_REQUIRES_ADMISSION");
        jdbc.update("""
            INSERT INTO crm.inv_quantity_basis(tenant_id,item_id,revision,unit_code,approved_by)
            VALUES (?,?,1,?,?)
            """,tenant,item,unitCode,actor);
        owner.userId();
        return basis;
    }

    @Transactional
    public long configure(VerifiedActor actor,UUID tenant,UUID location,UUID item,long expectedRevision,
                          boolean enabled,BigDecimal critical,BigDecimal warning,BigDecimal recovery){
        UUID user=admit(actor,tenant,location);
        lockPosition(tenant,location,item);
        Basis basis=basis(tenant,item);
        if(basis==null)throw new IllegalStateException("I01_OWNER_BASIS_REQUIRED");
        var policy=new Policy(basis,location,critical,warning,recovery);
        Revision old=latest(tenant,location,item,basis);
        long current=old==null?0:old.version();
        if(current!=expectedRevision)throw new IllegalStateException("I01_POLICY_REVISION_CONFLICT");
        if(old!=null&&old.enabled()==enabled&&same(old.policy(),policy)){
            actor.userId();return current;
        }
        long next=Math.addExact(current,1);
        jdbc.update("""
            INSERT INTO crm.inv_i01_policy_revision
             (tenant_id,location_id,item_id,revision,basis_revision,enabled,critical_qty,warning_qty,recovery_qty,approved_by)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            """,tenant,location,item,next,basis.revision(),enabled,critical,warning,recovery,user);
        jdbc.update("""
            UPDATE crm.inv_i01_signal_state SET policy_revision=?,quality=?,available_qty=NULL,evaluated_at=clock_timestamp()
            WHERE tenant_id=? AND location_id=? AND item_id=?
            """,next,enabled?"STALE":"NOT_CONFIGURED",tenant,location,item);
        actor.userId();
        return next;
    }

    @Transactional
    public Snapshot evaluate(VerifiedActor actor,UUID tenant,UUID location,UUID item){
        UUID user=admit(actor,tenant,location);
        var position=lockPosition(tenant,location,item);
        Basis basis=basis(tenant,item);
        Revision policy=basis==null?null:latest(tenant,location,item,basis);
        Snapshot old=read(tenant,location,item);
        if(policy==null){
            if(old!=null)throw new IllegalStateException("I01_POLICY_STATE_CONFLICT");
            actor.userId();
            return new Snapshot(0,position.rowVersion(),0,null,
                basis==null?Quality.UNKNOWN:Quality.NOT_CONFIGURED,null,null);
        }
        if(old!=null&&(old.sourceVersion()>position.rowVersion()||old.policyRevision()>policy.version()))
            throw new IllegalStateException("I01_STALE_SOURCE_OR_POLICY");
        var result=InventorySignalEvaluator.evaluate(policy.enabled()?policy.policy():null,
                new Observation(position,basis,Quality.READY),old==null?null:old.severity());
        if(old!=null&&old.policyRevision()==policy.version()&&old.sourceVersion()==position.rowVersion()
                &&old.quality()==Quality.READY&&(!Objects.equals(old.severity(),result.severity())
                ||result.available()==null||old.available().compareTo(result.available())!=0))
            throw new IllegalStateException("I01_SOURCE_VERSION_CONFLICT");
        long revision=old==null?0:old.transitionRevision();
        if(result.transition())revision=Math.addExact(revision,1);
        jdbc.update("""
            INSERT INTO crm.inv_i01_signal_state(tenant_id,location_id,item_id,policy_revision,source_version,
                  transition_revision,severity,quality,available_qty)
            VALUES (?,?,?,?,?,?,?,?,?)
            ON CONFLICT(tenant_id,location_id,item_id) DO UPDATE SET
              policy_revision=EXCLUDED.policy_revision,source_version=EXCLUDED.source_version,
              transition_revision=EXCLUDED.transition_revision,severity=EXCLUDED.severity,
              quality=EXCLUDED.quality,available_qty=EXCLUDED.available_qty,evaluated_at=clock_timestamp()
            """,tenant,location,item,policy.version(),position.rowVersion(),revision,name(result.severity()),
                result.quality().name(),result.available());
        UUID transition=null;
        if(result.transition()){
            transition=UUID.randomUUID();
            jdbc.update("""
                INSERT INTO crm.inv_i01_signal_transition(tenant_id,location_id,item_id,revision,id,policy_revision,
                    source_version,previous_severity,current_severity,on_hand,reserved,available_qty,evaluated_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,tenant,location,item,revision,transition,policy.version(),position.rowVersion(),
                old==null?null:name(old.severity()),name(result.severity()),position.onHand(),position.reserved(),result.available(),user);
        }
        actor.userId();
        return new Snapshot(policy.version(),position.rowVersion(),revision,result.severity(),result.quality(),result.available(),transition);
    }

    private UUID admit(VerifiedActor actor,UUID tenant,UUID location){
        UUID user=actor(actor);
        authorization.requireForCommand(user,tenant,DomainPermission.INVENTORY_SETTINGS_MANAGE);
        authorization.requireForCommand(user,tenant,DomainPermission.INVENTORY_STOCK_READ);
        scopes.requireAssigned(user,tenant,location);
        return user;
    }
    private static UUID actor(VerifiedActor actor){
        if(actor==null)throw new SecurityException("I01_ACTOR_REQUIRED");
        return actor.userId();
    }
    private StockBalanceDto lockPosition(UUID tenant,UUID location,UUID item){
        // Order: account/workspace -> location/assignment -> item -> position.
        // Never acquire a business lock after taking a signal lock.
        String kind=jdbc.query("SELECT kind FROM crm.cat_item WHERE tenant_id=? AND id=? AND state='PUBLISHED' FOR SHARE",
                rs->rs.next()?rs.getString(1):null,tenant,item);
        if(!"PRODUCT".equals(kind))throw new SecurityException("I01_ITEM_DENIED");
        return jdbc.query("""
            SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance
            WHERE tenant_id=? AND location_id=? AND item_id=? FOR UPDATE
            """,rs->{
                if(!rs.next())throw new IllegalStateException("I01_POSITION_NOT_INITIALIZED");
                var hand=rs.getBigDecimal(1);var reserved=rs.getBigDecimal(2);
                return new StockBalanceDto(tenant,location,item,hand,reserved,hand.subtract(reserved),rs.getLong(3));
            },tenant,location,item);
    }
    private Basis basis(UUID tenant,UUID item){
        return jdbc.query("SELECT unit_code,revision FROM crm.inv_quantity_basis WHERE tenant_id=? AND item_id=?",
            rs->rs.next()?new Basis(tenant,item,rs.getString(1),rs.getLong(2)):null,tenant,item);
    }
    private Revision latest(UUID tenant,UUID location,UUID item,Basis basis){
        return jdbc.query("""
            SELECT revision,enabled,critical_qty,warning_qty,recovery_qty,basis_revision
            FROM crm.inv_i01_policy_revision WHERE tenant_id=? AND location_id=? AND item_id=?
            ORDER BY revision DESC LIMIT 1
            """,rs->{
                if(!rs.next())return null;
                if(rs.getLong(6)!=basis.revision())throw new IllegalStateException("I01_BASIS_REVISION_CONFLICT");
                return new Revision(rs.getLong(1),rs.getBoolean(2),new Policy(basis,location,
                    rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getBigDecimal(5)));
            },tenant,location,item);
    }
    private Snapshot read(UUID tenant,UUID location,UUID item){
        return jdbc.query("""
            SELECT policy_revision,source_version,transition_revision,severity,quality,available_qty
            FROM crm.inv_i01_signal_state WHERE tenant_id=? AND location_id=? AND item_id=?
            """,rs->rs.next()?new Snapshot(rs.getLong(1),rs.getLong(2),rs.getLong(3),
                rs.getString(4)==null?null:Severity.valueOf(rs.getString(4)),Quality.valueOf(rs.getString(5)),
                rs.getBigDecimal(6),null):null,tenant,location,item);
    }
    private static boolean same(Policy a,Policy b){
        return a.basis().equals(b.basis())&&a.location().equals(b.location())
            &&a.critical().compareTo(b.critical())==0&&a.warning().compareTo(b.warning())==0&&a.recovery().compareTo(b.recovery())==0;
    }
    private static String name(Severity severity){return severity==null?null:severity.name();}
}

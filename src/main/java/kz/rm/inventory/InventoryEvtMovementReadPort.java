package kz.rm.inventory;

import kz.rm.iam.EvtPreviewAdmission;
import kz.rm.iam.WarehouseStaffScopeService;
import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;

/** Owner-controlled immutable movement metadata. No numeric quantity predicates
 * until an authoritative historical UOM contract is qualified. No current balance.
 */
@Service
public class InventoryEvtMovementReadPort {
    public record Projection(CanonicalFactKey key,UUID warehouse,UUID item,String direction,
                             Instant occurredAt,Instant recordedAt,long postingVersion){}
    public record VerifiedProjection(Projection facts,kz.rm.intelligence.CanonicalFactDeliveryService.Envelope envelope){}
    private final kz.rm.intelligence.CanonicalFactAppender canonical;
    private final JdbcTemplate jdbc;
    private final WarehouseStaffScopeService scope;
    public InventoryEvtMovementReadPort(JdbcTemplate jdbc,WarehouseStaffScopeService scope,kz.rm.intelligence.CanonicalFactAppender canonical){
        this.jdbc=jdbc;this.scope=scope;this.canonical=canonical;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public VerifiedProjection requireVerifiedMovement(EvtPreviewAdmission.InventoryPermit permit,UUID tenant,UUID recipient,CanonicalFactKey key){
        var facts=requireMovement(permit,tenant,recipient,key);
        var envelope=canonical.verifyExistingV2(key);
        permit.assertCurrent(tenant,recipient);
        return new VerifiedProjection(facts,envelope);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public Projection requireMovement(EvtPreviewAdmission.InventoryPermit permit,UUID tenant,UUID recipient,CanonicalFactKey key){
        if(permit==null||key==null||!key.tenantId().equals(tenant)||key.owner()!=CanonicalFactKey.Owner.INVENTORY||
                key.kind()!=CanonicalFactKey.Kind.STOCK_MOVEMENT)throw new SecurityException("EVT_MOVEMENT_DENIED");
        UUID operator=permit.operator(tenant,recipient);
        var projection=jdbc.query("""
            SELECT m.location_id,m.item_id,CASE WHEN m.delta_quantity>0 THEN 'IN' ELSE 'OUT' END,
                   m.occurred_at,m.recorded_at,m.posting_version
            FROM crm.inv_stock_movement m JOIN crm.int_canonical_fact f
              ON f.tenant_id=m.tenant_id AND f.source_id=m.id AND f.subject_id=m.item_id
                AND f.occurred_at=m.occurred_at AND f.recorded_at=m.recorded_at AND f.source_version=m.posting_version
            WHERE m.tenant_id=? AND m.id=? AND f.owner_module='INVENTORY' AND f.source_kind='STOCK_MOVEMENT'
              AND f.schema_version=2 AND m.posting_version>0 AND m.delta_quantity<>0
              AND m.balance_before+m.delta_quantity=m.balance_after
            """,rs->rs.next()?new Projection(key,rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getString(3),rs.getTimestamp(4).toInstant(),rs.getTimestamp(5).toInstant(),rs.getLong(6)):null,
                tenant,key.sourceId());
        if(projection==null)throw new SecurityException("EVT_MOVEMENT_DENIED");
        // Tenant permits already hold account/workspace fences. Location then assignment.
        for(UUID user:new java.util.TreeSet<>(java.util.List.of(operator,recipient)))
            scope.requireAssigned(user,tenant,projection.warehouse());
        permit.assertCurrent(tenant,recipient);
        return projection;
    }
}

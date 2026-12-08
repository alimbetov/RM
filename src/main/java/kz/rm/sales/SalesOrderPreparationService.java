package kz.rm.sales;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.iam.WarehouseStaffScopeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * QR-05 explicit pick and READY state machine, without stock movement.
 *
 * Every staff operation uses two fresh IAM domain gates + explicit warehouse
 * assignment. Existing SALES order lock serializes pick confirmations and
 * status transitions. A fully reserved order MUST be picked line-by-line
 * before READY; no unverified "all picked" flag is trusted.
 */
@Service
public class SalesOrderPreparationService {
    public record Receipt(UUID orderId,UUID warehouseId,String status,
                          long rowVersion) {}
    public record PickLine(UUID orderLineId,UUID itemId,int quantity) {}
    private record Order(String state,long version) {}
    private record Reservation(UUID orderLineId,UUID itemId,int quantity,
                               UUID warehouseId,String state) {}
    private record Stored(String hash,UUID actorId,String action,
                          Receipt result) {}

    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService warehouseScopes;

    public SalesOrderPreparationService(JdbcTemplate jdbc,
                TenantAuthorization authorization,
                WarehouseStaffScopeService warehouseScopes){
        this.jdbc=jdbc;
        this.authorization=authorization;
        this.warehouseScopes=warehouseScopes;
    }

    @Transactional
    public Receipt startPreparing(VerifiedActor staff,UUID tenant,UUID orderId,
                                  UUID warehouseId,long expectedVersion,
                                  String requestKey) {
        return execute(staff,tenant,orderId,warehouseId,
                expectedVersion,requestKey,"START",null,0);
    }

    @Transactional
    public Receipt confirmPicked(VerifiedActor staff,UUID tenant,UUID orderId,
                                 UUID warehouseId,UUID lineId,int quantity,
                                 long expectedVersion,String requestKey) {
        if(lineId==null||quantity<1||quantity>1000)
            throw new IllegalArgumentException("PICK_LINE_INVALID");
        return execute(staff,tenant,orderId,warehouseId,
                expectedVersion,requestKey,"PICK",lineId,quantity);
    }

    @Transactional
    public Receipt markReadyForPickup(VerifiedActor staff,UUID tenant,UUID orderId,
                                      UUID warehouseId,long expectedVersion,
                                      String requestKey) {
        return execute(staff,tenant,orderId,warehouseId,
                expectedVersion,requestKey,"READY",null,0);
    }



    public record PickingWork(int generation,UUID assignee,long rowVersion,String status) {}

    static int pickingGeneration(JdbcTemplate jdbc,UUID tenant,UUID order) {
        return jdbc.queryForObject("""
                SELECT picking_generation FROM crm.sales_order WHERE tenant_id=? AND id=?
                """,Integer.class,tenant,order);
    }

    private UUID currentPicker(UUID tenant,UUID order) {
        return jdbc.query("""
                SELECT assigned_to FROM crm.sales_picking_assignment
                WHERE tenant_id=? AND order_id=? ORDER BY assigned_version DESC LIMIT 1
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,order);
    }

    private void requireCurrentPicker(UUID tenant,UUID order,UUID actor) {
        UUID assigned=currentPicker(tenant,order);
        if(assigned!=null&&!assigned.equals(actor))
            throw new SecurityException("PICKING_ASSIGNEE_REQUIRED");
    }

    @Transactional
    public PickingWork getPickingWork(VerifiedActor staff,UUID tenant,UUID order,UUID warehouse) {
        UUID actor=staff.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_READ);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        validateFullReserves(tenant,order,warehouse);
        return new PickingWork(pickingGeneration(jdbc,tenant,order),currentPicker(tenant,order),
                current.version(),current.state());
    }

    public record QueueItem(UUID orderId,String status,long rowVersion,int generation,UUID assignee) {}

    @Transactional
    public java.util.List<QueueItem> queue(VerifiedActor staff,UUID tenant,UUID warehouse,int page,int size) {
        if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid page");
        UUID actor=staff.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_READ);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        return jdbc.query("""
                SELECT o.id,o.status,o.row_version,o.picking_generation,
                   (SELECT p.assigned_to FROM crm.sales_picking_assignment p
                    WHERE p.tenant_id=o.tenant_id AND p.order_id=o.id ORDER BY p.assigned_version DESC LIMIT 1)
                FROM crm.sales_order o WHERE o.tenant_id=?
                  AND o.status IN ('CONFIRMED','PREPARING','READY_FOR_PICKUP','REVERSE_PICK_PENDING')
                  AND EXISTS(SELECT 1 FROM crm.inv_stock_reservation r WHERE r.tenant_id=o.tenant_id
                    AND r.order_id=o.id AND r.location_id=? AND r.state='ACTIVE')
                  AND NOT EXISTS(SELECT 1 FROM crm.inv_stock_reservation r WHERE r.tenant_id=o.tenant_id
                    AND r.order_id=o.id AND r.location_id<>? AND r.state='ACTIVE')
                ORDER BY o.created_at,o.id LIMIT ? OFFSET ?
                """,(rs,n)->new QueueItem(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getInt(4),rs.getObject(5,UUID.class)),tenant,warehouse,warehouse,size,(long)page*size);
    }

    /** Discover unresolved assignments using the same terminal-state predicate as the IAM probe.
     * The result is warehouse-scoped, never an IAM-wide disclosure. */
    @Transactional
    public java.util.List<QueueItem> responsibility(VerifiedActor supervisor,UUID tenant,UUID warehouse,UUID assignee,int limit,int offset) {
        if(limit<1||limit>100||offset<0||offset>100000)throw new IllegalArgumentException("Invalid page");
        UUID actor=supervisor.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        return jdbc.query("""
            SELECT o.id,o.status,o.row_version,o.picking_generation,p.assigned_to
            FROM crm.sales_order o JOIN crm.sales_picking_assignment p
              ON p.tenant_id=o.tenant_id AND p.order_id=o.id
            WHERE o.tenant_id=? AND p.warehouse_id=? AND p.assigned_to=?
              AND o.status NOT IN ('COMPLETED','CANCELLED','REJECTED')
              AND NOT EXISTS(SELECT 1 FROM crm.sales_picking_assignment newer
                WHERE newer.tenant_id=p.tenant_id AND newer.order_id=p.order_id
                  AND newer.assigned_version>p.assigned_version)
            ORDER BY o.id LIMIT ? OFFSET ?
            """,(rs,n)->new QueueItem(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),
              rs.getInt(4),rs.getObject(5,UUID.class)),tenant,warehouse,assignee,limit,offset);
    }

    public record LineProgress(UUID orderLineId,UUID itemId,int quantity,boolean picked,boolean reversePicked,String sku) {}
    public record Progress(PickingWork work,java.util.List<LineProgress> lines,PreparationException incident) {}

    /** Same order and warehouse fences as the existing picking read. */
    @Transactional
    public Progress progress(VerifiedActor staff,UUID tenant,UUID order,UUID warehouse) {
        PickingWork work=getPickingWork(staff,tenant,order,warehouse);
        var lines=jdbc.query("""
                SELECT l.id,l.catalog_item_id_snapshot,l.quantity,
                  EXISTS(SELECT 1 FROM crm.sales_order_pick_confirmation p
                    WHERE p.tenant_id=l.tenant_id AND p.order_id=l.order_id
                      AND p.order_line_id=l.id AND p.warehouse_id=? AND p.picking_generation=?),
                  EXISTS(SELECT 1 FROM crm.sales_reverse_pick_line r
                    WHERE r.tenant_id=l.tenant_id AND r.order_id=l.order_id
                      AND r.order_line_id=l.id AND r.warehouse_id=? AND r.picking_generation=?),
                  c.sku
                FROM crm.sales_order_line l
                LEFT JOIN crm.cat_item c ON c.tenant_id=l.tenant_id AND c.id=l.catalog_item_id_snapshot
                WHERE l.tenant_id=? AND l.order_id=?
                ORDER BY l.id
                """,(rs,n)->{
                    String sku=rs.getString(6);
                    if(sku==null||sku.isBlank())throw new IllegalStateException("PICKING_SKU_SOURCE_MISSING");
                    return new LineProgress(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                        rs.getInt(3),rs.getBoolean(4),rs.getBoolean(5),sku);
                },
                warehouse,work.generation(),warehouse,work.generation(),tenant,order);
        var incident=openException(jdbc,tenant,order);
        if(incident!=null&&!warehouse.equals(incident.warehouseId()))throw new SecurityException("ORDER_NOT_ACCESSIBLE");
        return new Progress(work,java.util.List.copyOf(lines),incident);
    }

    /** Unfenced participant hint for the native adapter's ordered account locks.
     * Never returned to clients or used as authorization. */
    UUID assignmentParticipantHint(UUID tenant,UUID order){
        return currentPicker(tenant,order);
    }

    /** Explicit supervised assignment/handoff, not an IAM grant.
     * Unassigned historical orders retain shared-work behavior. */
    @Transactional
    public Receipt assignPicker(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                UUID recipient,long version,String key) {
        return assignPicker(supervisor,tenant,order,warehouse,recipient,version,key,currentPicker(tenant,order));
    }

    /** Native adapter supplies the same hint used for its account fence.
     * Never acquire a newly observed account after the native session locks. */
    @Transactional
    public Receipt assignPicker(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                UUID recipient,long version,String key,UUID previousHint) {
        requireExceptionKey(key,version);
        if(recipient==null)throw new IllegalArgumentException("PICKER_REQUIRED");
        authorization.requirePickingAssignment(supervisor,tenant,recipient,previousHint);
        UUID actor=supervisor.userId();
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        warehouseScopes.requireAssigned(recipient,tenant,warehouse);
        String action="PICK_ASSIGN";
        String fingerprint=hash(actor,order,warehouse,action,version,recipient,0);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        UUID previous=currentPicker(tenant,order);
        if(!java.util.Objects.equals(previousHint,previous))
            throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        boolean ordinary="CONFIRMED".equals(current.state())||"PREPARING".equals(current.state());
        boolean late="READY_FOR_PICKUP".equals(current.state())||"REVERSE_PICK_PENDING".equals(current.state());
        if(!ordinary){
            if(!late||previous==null||!leftPickerRecovery(actor,tenant,previous))
                throw new PickingConflictException(PickingConflictException.Code.PICK_ASSIGN_STATE_INVALID);
        }
        validateFullReserves(tenant,order,warehouse);
        if(recipient.equals(previous))throw new PickingConflictException(PickingConflictException.Code.PICKER_ALREADY_ASSIGNED);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO crm.sales_picking_assignment
                  (tenant_id,order_id,assigned_version,warehouse_id,assigned_by,previous_picker,assigned_to,assigned_at)
                VALUES (?,?,?,?,?,?,?,?)
                """,tenant,order,version+1,warehouse,actor,previous,recipient,now);
        return exceptionReceipt(tenant,order,warehouse,actor,current,version,key,action,null,fingerprint,now);
    }

    /** Late-state assignment is a responsibility-only owner recovery for a
     * definitively separated member. Membership is stable under the existing
     * workspace fence; do not restart picking, change proofs or release stock. */
    private boolean leftPickerRecovery(UUID actor,UUID tenant,UUID previous){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(
                SELECT 1 FROM public.iam_workspace w
                JOIN public.iam_org_membership owner
                  ON owner.organization_id=w.organization_id AND owner.user_id=?
                JOIN public.iam_org_membership former
                  ON former.organization_id=w.organization_id AND former.user_id=?
                WHERE w.id=? AND owner.role='OWNER' AND owner.status='ACTIVE'
                  AND former.status='LEFT')
            """,Boolean.class,actor,previous,tenant));
    }

    private void requireInterrupted(UUID tenant,UUID order,UUID warehouse,UUID incidentId) {
        var incident=openException(jdbc,tenant,order);
        if(incident==null||!incident.id().equals(incidentId)||incident.reason()!=ExceptionReason.INTERRUPTED
                ||!warehouse.equals(incident.warehouseId()))
            throw new PickingConflictException(PickingConflictException.Code.PICK_REPACK_REQUIRES_INTERRUPTED_HOLD);
    }

    private int currentReverseCount(UUID tenant,UUID order) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_reverse_pick_line
                WHERE tenant_id=? AND order_id=? AND picking_generation=?
                """,Integer.class,tenant,order,pickingGeneration(jdbc,tenant,order));
    }

    /** Confirm actual intact physical return; no inventory movement or release. */
    @Transactional
    public Receipt confirmRepackReturn(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                       UUID incidentId,UUID line,UUID item,int quantity,long version,String key) {
        requireExceptionKey(key,version);
        if(incidentId==null||line==null||item==null||quantity<1||quantity>1000)
            throw new IllegalArgumentException("REPACK_LINE_INVALID");
        UUID actor=supervisor.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        String action="REPACK_RETURN";
        String fingerprint=hash(actor,order,warehouse,action+":"+incidentId+":"+item,version,line,quantity);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        requireInterrupted(tenant,order,warehouse,incidentId);
        validateFullReserves(tenant,order,warehouse);
        int gen=pickingGeneration(jdbc,tenant,order);
        int matched=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_pick_confirmation
                WHERE tenant_id=? AND order_id=? AND order_line_id=? AND warehouse_id=?
                  AND item_id=? AND quantity=? AND picking_generation=?
                """,Integer.class,tenant,order,line,warehouse,item,quantity,gen);
        if(matched!=1)throw new IllegalArgumentException("REPACK_ORIGINAL_PICK_MISMATCH");
        int already=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_reverse_pick_line
                WHERE tenant_id=? AND order_line_id=? AND picking_generation=?
                """,Integer.class,tenant,line,gen);
        if(already!=0)throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_LINE_ALREADY_CONFIRMED);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO crm.sales_reverse_pick_line
                  (tenant_id,order_id,order_line_id,warehouse_id,item_id,quantity,confirmed_by,confirmed_at,picking_generation)
                VALUES (?,?,?,?,?,?,?,?,?)
                """,tenant,order,line,warehouse,item,quantity,actor,now,gen);
        return exceptionReceipt(tenant,order,warehouse,actor,current,version,key,action,line,fingerprint,now);
    }

    @Transactional
    public Receipt restartInterruptedPreparation(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                                UUID incidentId,long version,String key) {
        requireExceptionKey(key,version);
        if(incidentId==null)throw new IllegalArgumentException("PREPARATION_EXCEPTION_ID_REQUIRED");
        UUID actor=supervisor.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        String action="REPACK_RESTART";
        String fingerprint=hash(actor,order,warehouse,action,version,incidentId,0);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        requireInterrupted(tenant,order,warehouse,incidentId);
        if(!"PREPARING".equals(current.state())&&!"READY_FOR_PICKUP".equals(current.state()))
            throw new PickingConflictException(PickingConflictException.Code.PICK_REPACK_STATE_INVALID);
        validateFullReserves(tenant,order,warehouse);
        int gen=pickingGeneration(jdbc,tenant,order);
        int picked=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_pick_confirmation
                WHERE tenant_id=? AND order_id=? AND picking_generation=?
                """,Integer.class,tenant,order,gen);
        if(currentReverseCount(tenant,order)!=picked)
            throw new PickingConflictException(PickingConflictException.Code.REPACK_RETURN_INCOMPLETE);
        Timestamp now=Timestamp.from(Instant.now());
        closeIncident(tenant,order,incidentId,actor,"PHYSICAL_RECHECK",0,now);
        if(jdbc.update("""
                UPDATE crm.sales_order SET status='PREPARING',picking_generation=picking_generation+1
                WHERE tenant_id=? AND id=? AND status=? AND row_version=? AND picking_generation=?
                """,tenant,order,current.state(),version,gen)!=1)
            throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        if(!"PREPARING".equals(current.state()))appendPreparationStatus(tenant,order,"PREPARING",now);
        return exceptionReceipt(tenant,order,warehouse,actor,new Order("PREPARING",version),
                version,key,action,null,fingerprint,now);
    }

    private void appendPreparationStatus(UUID tenant,UUID order,String state,Timestamp now) {
        jdbc.update("""
                INSERT INTO crm.sales_order_status_event
                   (tenant_id,id,order_id,event_type,occurred_at)
                VALUES (?,?,?,?,?)
                """,tenant,UUID.randomUUID(),order,state,now);
    }

    /** Physical incident is a HOLD, never a stock adjustment or a cancellation. */
    public enum ExceptionReason { DAMAGED_ITEM, MISSING_ITEM, INTERRUPTED, REVERSE_SHORTAGE, BUYER_CHANGE }
    public record PreparationException(UUID id,ExceptionReason reason,UUID lineId,
                                       UUID warehouseId,long openedVersion) {}

    static PreparationException openException(JdbcTemplate jdbc,UUID tenant,UUID order) {
        return jdbc.query("""
                SELECT id,reason_code,line_id,warehouse_id,opened_version
                FROM crm.sales_preparation_exception
                WHERE tenant_id=? AND active_order_id=?
                """,rs->rs.next()?new PreparationException(rs.getObject(1,UUID.class),
                ExceptionReason.valueOf(rs.getString(2)),rs.getObject(3,UUID.class),
                rs.getObject(4,UUID.class),rs.getLong(5)):null,tenant,order);
    }

    static void assertNoOpenException(JdbcTemplate jdbc,UUID tenant,UUID order) {
        if(openException(jdbc,tenant,order)!=null)
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_EXCEPTION_OPEN);
    }

    @Transactional
    public PreparationException getOpenException(VerifiedActor staff,UUID tenant,UUID order,UUID warehouse) {
        UUID actor=staff.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_READ);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
        lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        // A warehouse grant alone does not authorize discovering an order
        // belonging to another warehouse, even when no incident exists.
        // Active reservations take precedence over historical reservations.
        boolean orderInWarehouse=Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM crm.inv_stock_reservation r
                    WHERE r.tenant_id=? AND r.order_id=? AND r.location_id=?
                      AND (r.state='ACTIVE' OR NOT EXISTS(
                          SELECT 1 FROM crm.inv_stock_reservation a
                          WHERE a.tenant_id=r.tenant_id AND a.order_id=r.order_id
                            AND a.state='ACTIVE'))
                      AND NOT EXISTS(
                          SELECT 1 FROM crm.inv_stock_reservation a
                          WHERE a.tenant_id=r.tenant_id AND a.order_id=r.order_id
                            AND a.state='ACTIVE' AND a.location_id<>r.location_id))
                """,Boolean.class,tenant,order,warehouse));
        if(!orderInWarehouse)throw new SecurityException("ORDER_NOT_ACCESSIBLE");
        var incident=openException(jdbc,tenant,order);
        if(incident!=null&&!warehouse.equals(incident.warehouseId()))
            throw new SecurityException("ORDER_NOT_ACCESSIBLE");
        return incident;
    }

    @Transactional
    public Receipt reportException(VerifiedActor staff,UUID tenant,UUID order,UUID warehouse,
                                   ExceptionReason reason,UUID line,long expectedVersion,String key) {
        if(reason==null||reason==ExceptionReason.BUYER_CHANGE)
            throw new IllegalArgumentException("PREPARATION_EXCEPTION_REASON_INVALID");
        UUID actor=staff.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CONFIRM);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
        lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        return openIncident(actor,tenant,order,warehouse,reason,line,expectedVersion,key);
    }

    // Only called after readOwn has authenticated the buyer and fenced the order.
    Receipt requestBuyerChange(UUID actor,UUID tenant,UUID order,UUID warehouse,long version,String key) {
        return openIncident(actor,tenant,order,warehouse,ExceptionReason.BUYER_CHANGE,null,version,key);
    }

    private Receipt openIncident(UUID actor,UUID tenant,UUID order,UUID warehouse,
                                 ExceptionReason reason,UUID line,long version,String key) {
        requireExceptionKey(key,version);
        String action="EXCEPTION_OPEN";
        String fingerprint=hash(actor,order,warehouse,action+":"+reason,version,line,0);
        Order current=lockOrder(tenant,order);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        assertNoOpenException(jdbc,tenant,order);
        boolean reverse="REVERSE_PICK_PENDING".equals(current.state());
        boolean ready="READY_FOR_PICKUP".equals(current.state());
        boolean preparing="PREPARING".equals(current.state());
        if(reason==ExceptionReason.BUYER_CHANGE?!ready:
                reason==ExceptionReason.REVERSE_SHORTAGE?!reverse:!(preparing||ready))
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_EXCEPTION_STATE_INVALID);
        boolean lineRequired=reason==ExceptionReason.DAMAGED_ITEM||reason==ExceptionReason.MISSING_ITEM
                ||reason==ExceptionReason.REVERSE_SHORTAGE;
        if(lineRequired!=(line!=null))throw new IllegalArgumentException("PREPARATION_EXCEPTION_LINE_REQUIRED");
        var reserved=validateFullReserves(tenant,order,warehouse);
        if(lineRequired&&reserved.stream().noneMatch(r->r.orderLineId().equals(line)))
            throw new IllegalArgumentException("PICK_LINE_NOT_FOUND");
        if(reverse&&jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_reverse_pick_line
                WHERE tenant_id=? AND order_id=? AND order_line_id=? AND picking_generation=?
                """,Integer.class,tenant,order,line,pickingGeneration(jdbc,tenant,order))!=0)
            throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_LINE_ALREADY_CONFIRMED);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO crm.sales_preparation_exception
                 (tenant_id,id,order_id,active_order_id,warehouse_id,line_id,reason_code,
                  opened_by,opened_at,opened_version)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """,tenant,UUID.randomUUID(),order,order,warehouse,line,reason.name(),actor,now,version+1);
        jdbc.update("""
                UPDATE crm.sales_pickup_credential
                SET state='REVOKED',active_order_id=NULL,revoked_at=?,row_version=row_version+1
                WHERE tenant_id=? AND order_id=? AND state='ISSUED'
                """,now,tenant,order);
        return exceptionReceipt(tenant,order,warehouse,actor,current,version,key,action,line,fingerprint,now);
    }

    /** Explicit supervisor evidence of intact replacement/recount; no implicit
     * inventory write-off, repair, or fabricated reverse-pick confirmation. */
    @Transactional
    public Receipt resolvePhysicalException(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                            UUID incidentId,int verifiedQuantity,long version,String key) {
        UUID actor=supervisor.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        requireExceptionKey(key,version);
        if(incidentId==null)throw new IllegalArgumentException("PREPARATION_EXCEPTION_ID_REQUIRED");
        String action="EXCEPTION_CLOSE";
        String fingerprint=hash(actor,order,warehouse,action,version,incidentId,verifiedQuantity);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        var incident=openException(jdbc,tenant,order);
        if(incident==null||!incident.id().equals(incidentId)||!warehouse.equals(incident.warehouseId()))
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_EXCEPTION_NOT_CURRENT);
        if(incident.reason()==ExceptionReason.BUYER_CHANGE)
            throw new PickingConflictException(PickingConflictException.Code.BUYER_CHANGE_DECISION_REQUIRED);
        if(incident.reason()==ExceptionReason.INTERRUPTED&&currentReverseCount(tenant,order)>0)
            throw new PickingConflictException(PickingConflictException.Code.REPACK_RESTART_REQUIRED);
        var reservations=validateFullReserves(tenant,order,warehouse);
        int required=incident.lineId()==null?0:reservations.stream()
                .filter(r->r.orderLineId().equals(incident.lineId())).findFirst().orElseThrow().quantity();
        if(verifiedQuantity!=required)throw new IllegalArgumentException("PHYSICAL_RECHECK_QUANTITY_MISMATCH");
        // An interrupted process may resume, not reset historical confirmations.
        Timestamp now=Timestamp.from(Instant.now());
        closeIncident(tenant,order,incidentId,actor,"PHYSICAL_RECHECK",verifiedQuantity,now);
        return exceptionReceipt(tenant,order,warehouse,actor,current,version,key,action,incident.lineId(),fingerprint,now);
    }

    // Invoked by the existing pickup cancellation owner inside its locked transaction.
    void approveBuyerChange(UUID tenant,UUID order,UUID warehouse,UUID actor,Timestamp now) {
        var incident=openException(jdbc,tenant,order);
        if(incident==null||incident.reason()!=ExceptionReason.BUYER_CHANGE
                ||!warehouse.equals(incident.warehouseId()))
            throw new PickingConflictException(PickingConflictException.Code.BUYER_CHANGE_REQUEST_REQUIRED);
        closeIncident(tenant,order,incident.id(),actor,"CANCEL_AND_REORDER",0,now);
    }

    @Transactional
    public Receipt declineBuyerChange(VerifiedActor supervisor,UUID tenant,UUID order,UUID warehouse,
                                      UUID incidentId,long version,String key) {
        UUID actor=supervisor.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        Order current=lockOrder(tenant,order);
        warehouseScopes.requireAssigned(actor,tenant,warehouse);
        requireExceptionKey(key,version);
        if(incidentId==null)throw new IllegalArgumentException("PREPARATION_EXCEPTION_ID_REQUIRED");
        String action="CHANGE_DECLINE";
        String fingerprint=hash(actor,order,warehouse,action,version,incidentId,0);
        Receipt replay=exceptionReplay(tenant,order,warehouse,actor,action,key,fingerprint);
        if(replay!=null)return replay;
        if(current.version()!=version)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        var incident=openException(jdbc,tenant,order);
        if(incident==null||!incident.id().equals(incidentId)||incident.reason()!=ExceptionReason.BUYER_CHANGE
                ||!warehouse.equals(incident.warehouseId()))
            throw new PickingConflictException(PickingConflictException.Code.BUYER_CHANGE_REQUEST_REQUIRED);
        Timestamp now=Timestamp.from(Instant.now());
        closeIncident(tenant,order,incidentId,actor,"CHANGE_DECLINED",0,now);
        return exceptionReceipt(tenant,order,warehouse,actor,current,version,key,action,null,fingerprint,now);
    }

    private void closeIncident(UUID tenant,UUID order,UUID id,UUID actor,String resolution,int quantity,Timestamp now) {
        if(jdbc.update("""
                UPDATE crm.sales_preparation_exception
                SET active_order_id=NULL,resolved_by=?,resolved_at=?,resolution_code=?,verified_quantity=?
                WHERE tenant_id=? AND id=? AND active_order_id=?
                """,actor,now,resolution,quantity,tenant,id,order)!=1)
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_EXCEPTION_NOT_CURRENT);
    }

    private static void requireExceptionKey(String key,long version) {
        if(version<0||key==null||!key.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("PREPARATION_INPUT_INVALID");
    }

    private Receipt exceptionReplay(UUID tenant,UUID order,UUID warehouse,UUID actor,
                                    String action,String key,String fingerprint) {
        return jdbc.query("""
                SELECT order_id,warehouse_id,actor_user_id,action_code,request_sha256,result_status,result_row_version
                FROM crm.sales_preparation_receipt WHERE tenant_id=? AND request_key=?
                """,rs->{
                    if(!rs.next())return null;
                    if(!order.equals(rs.getObject(1,UUID.class))||!warehouse.equals(rs.getObject(2,UUID.class))
                        ||!actor.equals(rs.getObject(3,UUID.class))||!action.equals(rs.getString(4))
                        ||!fingerprint.equals(rs.getString(5)))
                        throw new PickingConflictException(PickingConflictException.Code.PREPARATION_IDEMPOTENCY_CONFLICT);
                    return new Receipt(order,warehouse,rs.getString(6),rs.getLong(7));
                },tenant,key);
    }

    private Receipt exceptionReceipt(UUID tenant,UUID order,UUID warehouse,UUID actor,Order current,
                                     long version,String key,String action,UUID line,String fingerprint,Timestamp now) {
        if(jdbc.update("""
                UPDATE crm.sales_order SET row_version=row_version+1
                WHERE tenant_id=? AND id=? AND status=? AND row_version=?
                """,tenant,order,current.state(),version)!=1)
            throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        try {
            jdbc.update("""
                    INSERT INTO crm.sales_preparation_receipt
                      (tenant_id,request_key,actor_user_id,action_code,order_id,warehouse_id,line_id,
                       request_sha256,result_status,result_row_version,created_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """,tenant,key,actor,action,order,warehouse,line,fingerprint,current.state(),version+1,now);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // The sole unique key of this immutable receipt is (tenant_id,request_key).
            // Do not continue after a failed SQL statement; the entire command rolls back.
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_IDEMPOTENCY_CONFLICT);
        }
        return new Receipt(order,warehouse,current.state(),version+1);
    }

    private Receipt execute(VerifiedActor staff,UUID tenant,UUID orderId,
                            UUID warehouseId,long expectedVersion,String requestKey,
                            String action,UUID line,int quantity) {
        if(staff==null||tenant==null||orderId==null||warehouseId==null
                ||expectedVersion<0||requestKey==null
                ||!requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("PREPARATION_INPUT_INVALID");

        UUID actor=staff.userId();
        // For command all IAM suspension, membership and permission fences
        // are transaction-scoped. Warehouse-specific assignment is additional.
        authorization.requireForCommand(actor,tenant,
                DomainPermission.SALES_ORDER_CONFIRM);
        authorization.requireForCommand(actor,tenant,
                DomainPermission.INVENTORY_STOCK_READ);
        Order order=lockOrder(tenant,orderId);
        warehouseScopes.requireAssigned(actor,tenant,warehouseId);
        requireCurrentPicker(tenant,orderId,actor);
        String hash=hash(actor,orderId,warehouseId,action,expectedVersion,
                line,quantity);
        Stored replay=jdbc.query("""
                SELECT request_sha256,actor_user_id,action_code,
                       result_status,result_row_version
                FROM crm.sales_preparation_receipt
                WHERE tenant_id=? AND request_key=?
                """,rs->rs.next()?new Stored(rs.getString(1),
                rs.getObject(2,UUID.class),rs.getString(3),
                new Receipt(orderId,warehouseId,rs.getString(4),
                        rs.getLong(5))):null,tenant,requestKey);
        if(replay!=null){
            if(!hash.equals(replay.hash())||!actor.equals(replay.actorId())
                    ||!action.equals(replay.action()))
                throw new PickingConflictException(PickingConflictException.Code.PREPARATION_IDEMPOTENCY_CONFLICT);
            return replay.result();
        }

        assertNoOpenException(jdbc,tenant,orderId);
        if(order.version()!=expectedVersion)
            throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        List<Reservation> reservations=validateFullReserves(tenant,orderId,warehouseId);
        int generation=pickingGeneration(jdbc,tenant,orderId);
        String next;
        if("START".equals(action)){
            if(!"CONFIRMED".equals(order.state()))
                throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_CONFIRMED);
            next="PREPARING";
        }else if("PICK".equals(action)){
            if(!"PREPARING".equals(order.state()))
                throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_PREPARING);
            Reservation r=reservations.stream()
                    .filter(x->x.orderLineId().equals(line)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("PICK_LINE_NOT_FOUND"));
            if(r.quantity()!=quantity)
                throw new IllegalArgumentException("PICK_QUANTITY_MISMATCH");
            Integer already=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_order_pick_confirmation
                    WHERE tenant_id=? AND order_line_id=? AND picking_generation=?
                    """,Integer.class,tenant,line,generation);
            if(already!=null&&already>0)
                throw new PickingConflictException(PickingConflictException.Code.PICK_LINE_ALREADY_CONFIRMED);
            jdbc.update("""
                    INSERT INTO crm.sales_order_pick_confirmation
                      (tenant_id,id,order_id,order_line_id,warehouse_id,item_id,
                       quantity,picked_by,picked_at,picking_generation)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    """,tenant,UUID.randomUUID(),orderId,line,warehouseId,r.itemId(),
                    quantity,actor,Timestamp.from(Instant.now()),generation);
            next="PREPARING";
        }else if("READY".equals(action)){
            if(!"PREPARING".equals(order.state()))
                throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_PREPARING);
            int picked=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_order_pick_confirmation p
                    JOIN crm.sales_order_line l
                      ON l.tenant_id=p.tenant_id AND l.id=p.order_line_id
                     AND l.order_id=p.order_id
                    WHERE p.tenant_id=? AND p.order_id=? AND p.warehouse_id=?
                      AND p.quantity=l.quantity
                      AND p.item_id=l.catalog_item_id_snapshot AND p.picking_generation=?
                    """,Integer.class,tenant,orderId,warehouseId,generation);
            if(picked!=reservations.size())
                throw new PickingConflictException(PickingConflictException.Code.PICKING_INCOMPLETE);
            next="READY_FOR_PICKUP";
        }else throw new IllegalArgumentException("PREPARATION_ACTION_INVALID");

        int changed=jdbc.update("""
                UPDATE crm.sales_order SET status=?,row_version=row_version+1
                WHERE tenant_id=? AND id=? AND status=? AND row_version=?
                """,next,tenant,orderId,order.state(),expectedVersion);
        if(changed!=1)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        if(!next.equals(order.state())){
            appendPreparationStatus(tenant,orderId,next,Timestamp.from(Instant.now()));
        }
        Receipt result=new Receipt(orderId,warehouseId,next,expectedVersion+1);
        try {
            jdbc.update("""
                    INSERT INTO crm.sales_preparation_receipt
                      (tenant_id,request_key,actor_user_id,action_code,order_id,
                       warehouse_id,line_id,request_sha256,result_status,
                       result_row_version,created_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """,tenant,requestKey,actor,action,orderId,warehouseId,line,
                    hash,next,result.rowVersion(),Timestamp.from(Instant.now()));
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // The sole unique key of this immutable receipt is (tenant_id,request_key).
            // Do not continue after a failed SQL statement; the entire command rolls back.
            throw new PickingConflictException(PickingConflictException.Code.PREPARATION_IDEMPOTENCY_CONFLICT);
        }
        return result;
    }

    /** Used inside QR-06 after order lock. Never equate count of reservations
     * to count of lines without checking each exact item, quantity and location. */
    @Transactional(readOnly=true)
    List<PickLine> assertReadyPickedAndReserved(UUID tenant,UUID orderId,
                                                       UUID warehouseId) {
        List<Reservation> reserved=validateFullReserves(tenant,orderId,warehouseId);
        int picked=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_pick_confirmation p
                JOIN crm.sales_order_line l
                  ON l.tenant_id=p.tenant_id AND l.order_id=p.order_id
                 AND l.id=p.order_line_id
                WHERE p.tenant_id=? AND p.order_id=? AND p.warehouse_id=?
                  AND p.item_id=l.catalog_item_id_snapshot
                  AND p.quantity=l.quantity AND p.picking_generation=?
                """,Integer.class,tenant,orderId,warehouseId,pickingGeneration(jdbc,tenant,orderId));
        if(picked!=reserved.size())throw new PickingConflictException(PickingConflictException.Code.PICKING_INCOMPLETE);
        return reserved.stream()
                .map(r->new PickLine(r.orderLineId(),r.itemId(),r.quantity()))
                .toList();
    }

    private List<Reservation> validateFullReserves(UUID tenant,UUID orderId,
                                                    UUID warehouseId) {
        List<Reservation> reservations=jdbc.query("""
                SELECT l.id,l.catalog_item_id_snapshot,l.quantity,
                       r.location_id,r.state,r.quantity,r.item_id
                FROM crm.sales_order_line l
                LEFT JOIN crm.inv_stock_reservation r
                  ON r.tenant_id=l.tenant_id AND r.order_line_id=l.id
                 AND r.order_id=l.order_id
                WHERE l.tenant_id=? AND l.order_id=?
                ORDER BY l.catalog_item_id_snapshot,l.id
                """,(rs,n)->{
                    UUID item=rs.getObject(2,UUID.class);
                    UUID wh=rs.getObject(4,UUID.class);
                    String state=rs.getString(5);
                    BigDecimal qty=rs.getBigDecimal(6);
                    int ordered=rs.getInt(3);
                    if(item==null||wh==null||!"ACTIVE".equals(state)
                            ||!item.equals(rs.getObject(7,UUID.class))
                            ||!warehouseId.equals(wh)
                            ||qty==null||qty.compareTo(BigDecimal.valueOf(ordered))!=0)
                        throw new IllegalStateException("ORDER_FULL_RESERVATION_REQUIRED");
                    return new Reservation(rs.getObject(1,UUID.class),
                            item,ordered,wh,state);
                },tenant,orderId);
        if(reservations.isEmpty())
            throw new IllegalStateException("ORDER_FULL_RESERVATION_REQUIRED");
        Integer count=jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                  AND location_id=?
                """,Integer.class,tenant,orderId,warehouseId);
        if(count==null||count!=reservations.size())
            throw new IllegalStateException("ORDER_FULL_RESERVATION_REQUIRED");
        return reservations;
    }

    private Order lockOrder(UUID tenant,UUID order) {
        return jdbc.query("""
                SELECT status,row_version FROM crm.sales_order
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->{
                    if(!rs.next())throw new SecurityException("ORDER_NOT_ACCESSIBLE");
                    return new Order(rs.getString(1),rs.getLong(2));
                },tenant,order);
    }

    private static String hash(UUID actor,UUID order,UUID warehouse,String action,
                               long version,UUID line,int qty){
        String canonical="RM/QR-05/V1|"+actor+"|"+order+"|"+warehouse
                +"|"+action+"|"+version+"|"+line+"|"+qty;
        try{
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        }catch(Exception exception){
            throw new IllegalStateException("SHA-256 required",exception);
        }
    }
}

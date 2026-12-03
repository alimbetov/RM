package kz.rm.sales;

import jakarta.annotation.PostConstruct;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.iam.WarehouseStaffScopeService;
import kz.rm.inventory.OrderInventoryPort;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import kz.rm.intelligence.CanonicalFactAppender;
import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * QR-06: a buyer-owned one-time pickup proof, not an ORDER_REFERENCE.
 * Raw secret is only returned on issuance, and NEVER persisted or logged.
 * Every new handover requires two fresh tenant IAM permissions, a warehouse
 * assignment, valid unexpired credential and all FULL ACTIVE reservations.
 *
 * Handover transaction: order lock -> credential -> inventory port movement
 * -> order COMPLETED event -> immutable receipt -> proof CONSUMED.
 * All writes share one Spring/PostgreSQL transaction, no offline success.
 */
@Service
public class SalesPickupHandoverService {
    public record Issued(String rawProof,Instant expiresAt,int generation) {
        @Override public String toString(){return "Issued[rawProof=REDACTED]";}
    }
    public record Preview(UUID orderId,UUID warehouseId,String status,int lines,
                          Instant expiresAt,long rowVersion) {
        public Preview(UUID orderId,UUID warehouseId,String status,int lines,Instant expiresAt) {
            this(orderId,warehouseId,status,lines,expiresAt,0);
        }
    }
    public record Handover(UUID handoverId,UUID orderId,UUID warehouseId,
                           String status,int fulfilledLines,Instant completedAt) {}
    private record Locator(UUID orderId,UUID credentialId) {}
    private record Order(String state,long version) {}
    private record Credential(UUID id,UUID orderId,UUID warehouseId,String state,
                              Instant expiresAt,int generation) {}
    private record Reservation(UUID id,UUID itemId,BigDecimal quantity) {}
    private record Recorded(UUID orderId,UUID warehouseId,UUID staffId,
                            String fingerprint,Handover result) {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TTL=Duration.ofMinutes(10); // UAT policy
    private final JdbcTemplate jdbc;
    private final CanonicalFactAppender canonicalFacts;
    private final SalesOrderQrReferenceService orderQr;
    private final SalesOrderPreparationService preparation;
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    private final OrderInventoryPort inventory;
    private String nowSql;

    public SalesPickupHandoverService(JdbcTemplate jdbc,
                     SalesOrderQrReferenceService orderQr,
                     SalesOrderPreparationService preparation,
                     TenantAuthorization authorization,
                     WarehouseStaffScopeService scopes,
                     OrderInventoryPort inventory, CanonicalFactAppender canonicalFacts) {
        this.jdbc=jdbc;
        this.orderQr=orderQr;
        this.preparation=preparation;
        this.authorization=authorization;
        this.scopes=scopes;
        this.inventory=inventory;
        this.canonicalFacts=java.util.Objects.requireNonNull(canonicalFacts);
    }
    @PostConstruct
    void init() {
        String database=jdbc.execute((ConnectionCallback<String>) c ->
                c.getMetaData().getDatabaseProductName());
        nowSql=(database!=null &&
                database.toLowerCase(java.util.Locale.ROOT).contains("postgresql"))
                ?"SELECT clock_timestamp()":"SELECT CURRENT_TIMESTAMP";
    }


    @Transactional
    public SalesOrderPreparationService.Receipt requestReadyOrderChange(VerifiedActor buyer,String publicRef,
                                                                        long version,String key) {
        var order=orderQr.readOwn(buyer,publicRef);
        UUID tenant=jdbc.queryForObject("""
                SELECT tenant_id FROM crm.sales_order_qr_reference
                WHERE public_ref=? AND order_id=? AND state='ACTIVE'
                """,UUID.class,publicRef,order.orderId());
        var warehouses=jdbc.query("""
                SELECT DISTINCT location_id FROM crm.inv_stock_reservation
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,(rs,n)->rs.getObject(1,UUID.class),tenant,order.orderId());
        if(warehouses.size()!=1)throw new IllegalStateException("WAREHOUSE_NOT_UNIQUE");
        return preparation.requestBuyerChange(buyer.userId(),tenant,order.orderId(),warehouses.getFirst(),version,key);
    }

    @Transactional
    public boolean hasOpenPreparationException(VerifiedActor buyer,String publicRef) {
        var order=orderQr.readOwn(buyer,publicRef);
        UUID tenant=jdbc.queryForObject("""
                SELECT tenant_id FROM crm.sales_order_qr_reference
                WHERE public_ref=? AND order_id=? AND state='ACTIVE'
                """,UUID.class,publicRef,order.orderId());
        return SalesOrderPreparationService.openException(jdbc,tenant,order.orderId())!=null;
    }

    /** Accept the buyer's request by safely cancelling; new basket is a new order. */
    @Transactional
    public SalesOrderPreparationService.Receipt startBuyerChangeRecovery(
            VerifiedActor manager,UUID tenant,UUID order,UUID warehouse,long version,String key) {
        return reversePick(manager,tenant,order,warehouse,version,key,"CHANGE_START",null,null,0);
    }

    /**
     * An issue request with an existing requestKey never returns a cached raw
     * proof: it fails as RECOVERY_REQUIRED. Buyer can present a NEW key to
     * revoke the old secret and issue another generation. No secret replay.
     */
    @Transactional
    public Issued issue(VerifiedActor buyer,String orderPublicRef,String requestKey){
        requireKey(requestKey);
        var verifiedOrder=orderQr.readOwn(buyer,orderPublicRef);
        UUID orderId=verifiedOrder.orderId();
        UUID tenant=jdbc.query("""
                SELECT r.tenant_id FROM crm.sales_order_qr_reference r
                WHERE r.public_ref=? AND r.order_id=? AND r.state='ACTIVE'
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,
                orderPublicRef,orderId);
        if(tenant==null)throw new SecurityException("ORDER_NOT_ACCESSIBLE");
        Order order=lockOrder(tenant,orderId);
        SalesOrderPreparationService.assertNoOpenException(jdbc,tenant,orderId);
        if(!"READY_FOR_PICKUP".equals(order.state()))
            throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_READY);
        List<UUID> warehouses=jdbc.query("""
                SELECT DISTINCT location_id FROM crm.inv_stock_reservation
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                ORDER BY location_id
                """,(rs,n)->rs.getObject(1,UUID.class),tenant,orderId);
        if(warehouses.size()!=1)throw new IllegalStateException("WAREHOUSE_NOT_UNIQUE");
        UUID warehouse=warehouses.getFirst();
        preparation.assertReadyPickedAndReserved(tenant,orderId,warehouse);
        Integer reused=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_pickup_credential
                WHERE tenant_id=? AND request_key=?
                """,Integer.class,tenant,requestKey);
        if(reused!=null&&reused!=0)
            throw new PickingConflictException(PickingConflictException.Code.PICKUP_PROOF_RECOVERY_REQUIRED);
        Integer max=jdbc.queryForObject("""
                SELECT COALESCE(MAX(generation),0)
                FROM crm.sales_pickup_credential
                WHERE tenant_id=? AND order_id=?
                """,Integer.class,tenant,orderId);
        int generation=(max==null?0:max)+1;
        Instant now=serverNow();
        jdbc.update("""
                UPDATE crm.sales_pickup_credential
                SET state='REVOKED',active_order_id=NULL,revoked_at=?,
                    row_version=row_version+1
                WHERE tenant_id=? AND order_id=? AND state='ISSUED'
                """,Timestamp.from(now),tenant,orderId);
        byte[] bytes=new byte[32];
        RANDOM.nextBytes(bytes);
        String raw=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        byte[] digest=digest(tenant,warehouse,raw);
        try {
            jdbc.update("""
                    INSERT INTO crm.sales_pickup_credential
                      (tenant_id,id,order_id,warehouse_id,active_order_id,
                       credential_digest,generation,state,issued_at,expires_at,
                       issued_by,request_key)
                    VALUES (?,?,?,?,?,?,?,'ISSUED',?,?,?,?)
                    """,tenant,UUID.randomUUID(),orderId,warehouse,orderId,
                    digest,generation,Timestamp.from(now),
                    Timestamp.from(now.plus(TTL)),buyer.userId(),requestKey);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // Per-order uniqueness is fenced above. A competing order can still
            // win the tenant-wide request key; fail the entire transaction.
            throw new PickingConflictException(PickingConflictException.Code.PICKUP_PROOF_RECOVERY_REQUIRED);
        }
        audit(tenant,buyer.userId(),orderId,"PICKUP_CREDENTIAL_ISSUED");
        return new Issued(raw,now.plus(TTL),generation);
    }

    /**
     * Preview never marks a credential consumed and never mutates the order,
     * reservation or inventory ledger. It is not physical handover.
     */
    @Transactional
    public Preview preview(VerifiedActor staff,UUID tenant,UUID warehouse,
                           String rawProof) {
        requireProof(rawProof);
        if(staff==null||tenant==null||warehouse==null)
            throw new SecurityException("WAREHOUSE_STAFF_REQUIRED");
        UUID actor=staff.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_READ);
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
        Locator target=lookup(tenant,warehouse,rawProof);
        if(target==null)throw new SecurityException("PICKUP_CREDENTIAL_UNAVAILABLE");
        Order order=lockOrder(tenant,target.orderId());
        scopes.requireAssigned(actor,tenant,warehouse);
        Credential proof=lockCredential(tenant,target.credentialId());
        validateProof(proof,target.orderId(),warehouse);
        SalesOrderPreparationService.assertNoOpenException(jdbc,tenant,target.orderId());
        if(!"READY_FOR_PICKUP".equals(order.state()))
            throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_READY);
        int count=preparation.assertReadyPickedAndReserved(tenant,target.orderId(),
                warehouse).size();
        return new Preview(target.orderId(),warehouse,order.state(),count,
                proof.expiresAt(),order.version());
    }

    @Transactional
    public Handover complete(VerifiedActor staff,UUID tenant,UUID warehouse,
                             String rawProof,boolean explicitConfirm,
                             long expectedOrderVersion,String requestKey) {
        if(!explicitConfirm)throw new SecurityException("EXPLICIT_HANDOVER_CONFIRM_REQUIRED");
        requireKey(requestKey);
        requireProof(rawProof);
        if(staff==null||tenant==null||warehouse==null||expectedOrderVersion<0)
            throw new SecurityException("WAREHOUSE_STAFF_REQUIRED");
        UUID actor=staff.userId();
        var sales=authorization.requireForCommand(actor,tenant,
                DomainPermission.SALES_ORDER_FULFILL);
        var stock=authorization.requireForCommand(actor,tenant,
                DomainPermission.INVENTORY_FULFILL);
        Locator target=lookup(tenant,warehouse,rawProof);
        if(target==null)throw new SecurityException("PICKUP_CREDENTIAL_UNAVAILABLE");
        Order order=lockOrder(tenant,target.orderId());
        scopes.requireAssigned(actor,tenant,warehouse);
        String fingerprint=fingerprint(actor,target.orderId(),warehouse,
                rawProof,expectedOrderVersion);
        Recorded prior=jdbc.query("""
                SELECT order_id,warehouse_id,staff_actor_id,request_sha256,
                       id,happened_at FROM crm.sales_pickup_handover
                WHERE tenant_id=? AND request_key=?
                """,rs->rs.next()?new Recorded(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                rs.getString(4),new Handover(rs.getObject(5,UUID.class),
                rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                "COMPLETED",0,rs.getTimestamp(6).toInstant())):null,tenant,requestKey);
        if(prior!=null){
            if(!prior.orderId().equals(target.orderId())
                    ||!prior.warehouseId().equals(warehouse)
                    ||!prior.staffId().equals(actor)
                    ||!prior.fingerprint().equals(fingerprint))
                throw new PickingConflictException(PickingConflictException.Code.HANDOVER_IDEMPOTENCY_CONFLICT);
            Integer lineCount=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_pickup_handover_line
                    WHERE tenant_id=? AND handover_id=?
                    """,Integer.class,tenant,prior.result().handoverId());
            if(lineCount==null||lineCount<1)
                throw new IllegalStateException("HANDOVER_RECEIPT_INCONSISTENT");
            return new Handover(prior.result().handoverId(),target.orderId(),warehouse,
                    "COMPLETED",lineCount,prior.result().completedAt());
        }

        SalesOrderPreparationService.assertNoOpenException(jdbc,tenant,target.orderId());
        if(!"READY_FOR_PICKUP".equals(order.state())
                ||order.version()!=expectedOrderVersion)
            throw new PickingConflictException(PickingConflictException.Code.ORDER_NOT_READY_OR_VERSION_CHANGED);
        Credential proof=lockCredential(tenant,target.credentialId());
        validateProof(proof,target.orderId(),warehouse);
        List<SalesOrderPreparationService.PickLine> lines=
                preparation.assertReadyPickedAndReserved(tenant,target.orderId(),warehouse);
        List<Reservation> reservations=jdbc.query("""
                SELECT r.id,r.item_id,r.quantity
                FROM crm.inv_stock_reservation r
                JOIN crm.sales_order_line l
                 ON l.tenant_id=r.tenant_id AND l.id=r.order_line_id
                WHERE r.tenant_id=? AND r.order_id=? AND r.state='ACTIVE'
                  AND r.location_id=?
                ORDER BY l.catalog_item_id_snapshot,l.id
                """,(rs,n)->new Reservation(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getBigDecimal(3)),
                tenant,target.orderId(),warehouse);
        if(reservations.size()!=lines.size()||reservations.isEmpty())
            throw new IllegalStateException("ORDER_FULL_RESERVATION_REQUIRED");
        // All reservations are posted via the authoritative INVENTORY port.
        // The same transaction rolls back ALL preceding movements if the final
        // line fails, including the order status, handover and credential.
        for(Reservation reservation:reservations)
            inventory.fulfill(sales,stock,reservation.id());

        Timestamp now=Timestamp.from(serverNow());
        int updated=jdbc.update("""
                UPDATE crm.sales_order SET status='COMPLETED',row_version=row_version+1
                WHERE tenant_id=? AND id=? AND status='READY_FOR_PICKUP'
                  AND row_version=?
                """,tenant,target.orderId(),expectedOrderVersion);
        if(updated!=1)throw new PickingConflictException(PickingConflictException.Code.ORDER_HANDOVER_VERSION_CONFLICT);
        UUID event=UUID.randomUUID(),handover=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.sales_order_status_event
                 (tenant_id,id,order_id,event_type,occurred_at)
                VALUES (?,?,?,'COMPLETED',?)
                """,tenant,event,target.orderId(),now);
        if(canonicalFacts.append(new CanonicalFactKey(tenant,CanonicalFactKey.Owner.SALES,CanonicalFactKey.Kind.ORDER_COMPLETED,event))
                !=CanonicalFactAppender.Outcome.INSERTED)
            throw new IllegalStateException("CANONICAL_NEW_SOURCE_ALREADY_PRESENT");
        try {
            jdbc.update("""
                    INSERT INTO crm.sales_pickup_handover
                     (tenant_id,id,order_id,warehouse_id,credential_id,staff_actor_id,
                      request_key,request_sha256,status_event_id,happened_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    """,tenant,handover,target.orderId(),warehouse,target.credentialId(),
                    actor,requestKey,fingerprint,event,now);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // Per-order uniqueness is fenced above. A competing order can still
            // win the tenant-wide request key; fail the entire transaction.
            throw new PickingConflictException(PickingConflictException.Code.HANDOVER_IDEMPOTENCY_CONFLICT);
        }
        for(Reservation reservation:reservations){
            UUID movement=jdbc.queryForObject("""
                    SELECT id FROM crm.inv_stock_movement
                    WHERE tenant_id=? AND reservation_id=?
                      AND movement_kind='FULFILLMENT'
                    """,UUID.class,tenant,reservation.id());
            if(movement==null)throw new IllegalStateException("MOVEMENT_PROOF_MISSING");
            jdbc.update("""
                    INSERT INTO crm.sales_pickup_handover_line
                     (tenant_id,handover_id,reservation_id,movement_id,quantity)
                    VALUES (?,?,?,?,?)
                    """,tenant,handover,reservation.id(),movement,reservation.quantity());
        }
        updated=jdbc.update("""
                UPDATE crm.sales_pickup_credential
                SET state='CONSUMED',active_order_id=NULL,consumed_at=?,
                    row_version=row_version+1
                WHERE tenant_id=? AND id=? AND state='ISSUED'
                  AND active_order_id=?
                """,now,tenant,target.credentialId(),target.orderId());
        if(updated!=1)throw new PickingConflictException(PickingConflictException.Code.PICKUP_CREDENTIAL_RACE);
        audit(tenant,actor,target.orderId(),"PICKUP_HANDOVER_COMPLETED");
        return new Handover(handover,target.orderId(),warehouse,"COMPLETED",
                reservations.size(),now.toInstant());
    }

    // The reverse-pick workflow owns the same order row as issue/preview/handover.
    // No stock release is permitted until every original picked line is confirmed.
    private static final String REVERSE_PENDING="REVERSE_PICK_PENDING";

    @Transactional
    public SalesOrderPreparationService.Receipt startPickupNoShowRecovery(
            VerifiedActor manager,UUID tenant,UUID order,UUID warehouse,
            long expectedVersion,String requestKey) {
        return reversePick(manager,tenant,order,warehouse,expectedVersion,requestKey,
                "NO_SHOW_START",null,null,0);
    }

    @Transactional
    public SalesOrderPreparationService.Receipt confirmReversePickLine(
            VerifiedActor manager,UUID tenant,UUID order,UUID warehouse,
            UUID line,UUID item,int quantity,long expectedVersion,String requestKey) {
        if(line==null||item==null||quantity<1||quantity>1000)
            throw new IllegalArgumentException("REVERSE_PICK_LINE_INVALID");
        return reversePick(manager,tenant,order,warehouse,expectedVersion,requestKey,
                "REVERSE_PICK",line,item,quantity);
    }

    @Transactional
    public SalesOrderPreparationService.Receipt completePickupNoShowRecovery(
            VerifiedActor manager,UUID tenant,UUID order,UUID warehouse,
            long expectedVersion,String requestKey) {
        return reversePick(manager,tenant,order,warehouse,expectedVersion,requestKey,
                "NO_SHOW_COMPLETE",null,null,0);
    }

    private SalesOrderPreparationService.Receipt reversePick(
            VerifiedActor manager,UUID tenant,UUID orderId,UUID warehouse,
            long expectedVersion,String requestKey,String action,UUID line,UUID item,int quantity) {
        requireKey(requestKey);
        if(manager==null||tenant==null||orderId==null||warehouse==null||expectedVersion<0)
            throw new IllegalArgumentException("REVERSE_PICK_INPUT_INVALID");
        UUID actor=manager.userId();
        var sales=authorization.requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        var stock=authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        Order order=lockOrder(tenant,orderId);
        scopes.requireAssigned(actor,tenant,warehouse);
        String hash=reverseFingerprint(actor,orderId,warehouse,action,expectedVersion,line,item,quantity);
        // Reuse immutable preparation receipts, with a distinct action/fingerprint domain.
        var receipt=jdbc.query("""
                SELECT request_sha256,actor_user_id,action_code,order_id,warehouse_id,
                       result_status,result_row_version
                FROM crm.sales_preparation_receipt WHERE tenant_id=? AND request_key=?
                """,rs->{
                    if(!rs.next())return null;
                    if(!hash.equals(rs.getString(1))||!actor.equals(rs.getObject(2,UUID.class))
                       ||!action.equals(rs.getString(3))||!orderId.equals(rs.getObject(4,UUID.class))
                       ||!warehouse.equals(rs.getObject(5,UUID.class)))
                        throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_IDEMPOTENCY_CONFLICT);
                    return new SalesOrderPreparationService.Receipt(orderId,warehouse,
                            rs.getString(6),rs.getLong(7));
                },tenant,requestKey);
        if(receipt!=null)return receipt;
        if(order.version()!=expectedVersion)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        boolean buyerChange="CHANGE_START".equals(action);
        boolean start="NO_SHOW_START".equals(action)||buyerChange;
        if(!buyerChange)SalesOrderPreparationService.assertNoOpenException(jdbc,tenant,orderId);
        if(!(start?"READY_FOR_PICKUP":REVERSE_PENDING).equals(order.state()))
            throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_STATE_INVALID);
        // No fulfillment or historical terminal reserve may exist.
        var picked=preparation.assertReadyPickedAndReserved(tenant,orderId,warehouse);
        int pickingGeneration=SalesOrderPreparationService.pickingGeneration(jdbc,tenant,orderId);
        List<UUID> reserves=jdbc.query("""
                SELECT id FROM crm.inv_stock_reservation
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE' AND location_id=?
                ORDER BY location_id,item_id,id
                """,(rs,n)->rs.getObject(1,UUID.class),tenant,orderId,warehouse);
        int total=jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=?
                """,Integer.class,tenant,orderId);
        int fulfilled=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=? AND order_id=?
                """,Integer.class,tenant,orderId);
        if(reserves.size()!=picked.size()||total!=picked.size()||fulfilled!=0)
            throw new IllegalStateException("ORDER_FULL_RESERVATION_REQUIRED");
        manager.userId();
        Timestamp now=Timestamp.from(serverNow());
        String next=REVERSE_PENDING;
        if(start){
            if(buyerChange)preparation.approveBuyerChange(tenant,orderId,warehouse,actor,now);
            jdbc.update("""
                    UPDATE crm.sales_pickup_credential
                    SET state='REVOKED',active_order_id=NULL,revoked_at=?,row_version=row_version+1
                    WHERE tenant_id=? AND order_id=? AND state='ISSUED'
                    """,now,tenant,orderId);
        }else if("REVERSE_PICK".equals(action)){
            var original=picked.stream().filter(p->p.orderLineId().equals(line)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("REVERSE_PICK_LINE_NOT_FOUND"));
            if(!item.equals(original.itemId())||quantity!=original.quantity())
                throw new IllegalArgumentException("REVERSE_PICK_ITEM_OR_QUANTITY_MISMATCH");
            int already=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_reverse_pick_line
                    WHERE tenant_id=? AND order_line_id=? AND picking_generation=?
                    """,Integer.class,tenant,line,pickingGeneration);
            if(already!=0)throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_LINE_ALREADY_CONFIRMED);
            jdbc.update("""
                    INSERT INTO crm.sales_reverse_pick_line
                      (tenant_id,order_id,order_line_id,warehouse_id,item_id,quantity,
                       confirmed_by,confirmed_at,picking_generation)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """,tenant,orderId,line,warehouse,item,quantity,actor,now,pickingGeneration);
        }else if("NO_SHOW_COMPLETE".equals(action)){
            int reversed=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_reverse_pick_line
                    WHERE tenant_id=? AND order_id=? AND warehouse_id=? AND picking_generation=?
                    """,Integer.class,tenant,orderId,warehouse,pickingGeneration);
            if(reversed!=picked.size())throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_INCOMPLETE);
            // Existing inventory owner is the sole stock writer. No receipt,
            // adjustment, return or fulfillment movement is synthesized.
            for(UUID reservation:reserves)inventory.release(sales,stock,reservation);
            next="CANCELLED";
        }else throw new IllegalArgumentException("REVERSE_PICK_ACTION_INVALID");
        int changed=jdbc.update("""
                UPDATE crm.sales_order SET status=?,row_version=row_version+1
                WHERE tenant_id=? AND id=? AND status=? AND row_version=?
                """,next,tenant,orderId,order.state(),expectedVersion);
        if(changed!=1)throw new PickingConflictException(PickingConflictException.Code.ORDER_VERSION_CONFLICT);
        if(!next.equals(order.state())){
            UUID event=UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO crm.sales_order_status_event
                      (tenant_id,id,order_id,event_type,occurred_at)
                    VALUES (?,?,?,?,?)
                    """,tenant,event,orderId,next,now);
            if("CANCELLED".equals(next)&&canonicalFacts.append(new CanonicalFactKey(
                    tenant,CanonicalFactKey.Owner.SALES,CanonicalFactKey.Kind.ORDER_CANCELLED,event))
                    !=CanonicalFactAppender.Outcome.INSERTED)
                throw new IllegalStateException("CANONICAL_NEW_SOURCE_ALREADY_PRESENT");
        }
        try {
            jdbc.update("""
                    INSERT INTO crm.sales_preparation_receipt
                      (tenant_id,request_key,actor_user_id,action_code,order_id,warehouse_id,line_id,
                       request_sha256,result_status,result_row_version,created_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """,tenant,requestKey,actor,action,orderId,warehouse,line,hash,next,expectedVersion+1,now);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // The sole unique key of this immutable receipt is (tenant_id,request_key).
            // Do not continue after a failed SQL statement; the entire command rolls back.
            throw new PickingConflictException(PickingConflictException.Code.REVERSE_PICK_IDEMPOTENCY_CONFLICT);
        }
        return new SalesOrderPreparationService.Receipt(orderId,warehouse,next,expectedVersion+1);
    }

    private static String reverseFingerprint(UUID actor,UUID order,UUID warehouse,
                                             String action,long version,UUID line,UUID item,int quantity){
        String canonical="RM/NO-SHOW/V1|"+actor+"|"+order+"|"+warehouse+"|"
                +action+"|"+version+"|"+line+"|"+item+"|"+quantity;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException e){
            throw new IllegalStateException("SHA-256 unavailable",e);
        }
    }

    private Locator lookup(UUID tenant,UUID warehouse,String raw){
        byte[] hash=digest(tenant,warehouse,raw);
        return jdbc.query("""
                SELECT order_id,id FROM crm.sales_pickup_credential
                WHERE tenant_id=? AND warehouse_id=? AND credential_digest=?
                """,rs->rs.next()?new Locator(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class)):null,tenant,warehouse,hash);
    }

    private Credential lockCredential(UUID tenant,UUID id){
        return jdbc.query("""
                SELECT id,order_id,warehouse_id,state,expires_at,generation
                FROM crm.sales_pickup_credential
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->rs.next()?new Credential(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                rs.getString(4),rs.getTimestamp(5).toInstant(),rs.getInt(6)):null,
                tenant,id);
    }

    private void validateProof(Credential proof,UUID order,UUID warehouse){
        if(proof==null||!proof.orderId().equals(order)
                ||!proof.warehouseId().equals(warehouse)
                ||!"ISSUED".equals(proof.state()))
            throw new SecurityException("PICKUP_CREDENTIAL_UNAVAILABLE");
        // PostgreSQL clock_timestamp() is the actual database current time,
        // NOT the transaction start timestamp or scan/preview time.
        if(!serverNow().isBefore(proof.expiresAt()))
            throw new SecurityException("PICKUP_CREDENTIAL_EXPIRED");
    }

    private Order lockOrder(UUID tenant,UUID order){
        return jdbc.query("""
                SELECT status,row_version FROM crm.sales_order
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->{
                    if(!rs.next())throw new SecurityException("ORDER_NOT_ACCESSIBLE");
                    return new Order(rs.getString(1),rs.getLong(2));
                },tenant,order);
    }

    private Instant serverNow(){
        return jdbc.queryForObject(nowSql,Timestamp.class).toInstant()
                .truncatedTo(ChronoUnit.MICROS);
    }

    private static byte[] digest(UUID tenant,UUID warehouse,String raw){
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest(("RM/PICKUP/QR-06/V1|"+tenant+"|"+warehouse+"|"+raw)
                        .getBytes(StandardCharsets.UTF_8));
        }catch(Exception e){
            throw new IllegalStateException("SHA-256 unavailable",e);
        }
    }
    private static String fingerprint(UUID actor,UUID order,UUID wh,
                                      String raw,long version){
        String canonical="RM/HANDOVER/V1|"+actor+"|"+order+"|"+wh+"|"
                +HexFormat.of().formatHex(digestFromProof(raw))+"|"+version;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        }catch(Exception e){
            throw new IllegalStateException("SHA-256 unavailable",e);
        }
    }
    private static byte[] digestFromProof(String proof){
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(proof.getBytes(StandardCharsets.UTF_8));
        }catch(Exception e){
            throw new IllegalStateException("SHA-256 unavailable",e);
        }
    }
    private static void requireKey(String key){
        if(key==null||!key.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("PICKUP_REQUEST_KEY_INVALID");
    }
    private static void requireProof(String proof){
        if(proof==null||!proof.matches("[A-Za-z0-9_-]{43}"))
            throw new SecurityException("PICKUP_CREDENTIAL_UNAVAILABLE");
    }
    private void audit(UUID tenant,UUID actor,UUID order,String action){
        jdbc.update("""
                INSERT INTO crm.audit_event
                 (tenant_id,id,actor_user_id,entity_id,action_code,occurred_at)
                VALUES (?,?,?,?,?,?)
                """,tenant,UUID.randomUUID(),actor,order,action,
                Timestamp.from(Instant.now()));
    }
}

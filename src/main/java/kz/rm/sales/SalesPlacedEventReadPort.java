package kz.rm.sales;

import kz.rm.iam.EvtPreviewAdmission;
import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** SALES-owned minimal source projection; never returns raw order or buyer data.
 * PLACED is a historical occurrence, not an assertion of current order status.
 */
@Service
public class SalesPlacedEventReadPort {
    private final kz.rm.intelligence.CanonicalFactAppender canonical;
    private final JdbcTemplate jdbc;
    public SalesPlacedEventReadPort(JdbcTemplate jdbc,kz.rm.intelligence.CanonicalFactAppender canonical) { this.jdbc = jdbc; this.canonical=canonical; }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID requireOrder(EvtPreviewAdmission.Permit permit, UUID tenant, UUID recipient, UUID eventId) {
        return requireStatusOrder(permit,tenant,recipient,eventId,CanonicalFactKey.Kind.ORDER_PLACED);
    }
    private UUID requireStatusOrder(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,UUID eventId,CanonicalFactKey.Kind kind){
        if (permit == null || eventId == null || kind==null || kind==CanonicalFactKey.Kind.STOCK_MOVEMENT) throw new SecurityException("EVT_SOURCE_DENIED");
        String status=switch(kind){case ORDER_PLACED->"PLACED";case ORDER_CONFIRMED->"CONFIRMED";case ORDER_COMPLETED->"COMPLETED";case ORDER_CANCELLED->"CANCELLED";default->throw new SecurityException("EVT_SOURCE_DENIED");};
        permit.assertCurrent(tenant, recipient);
        UUID order = jdbc.query("""
            SELECT e.order_id
            FROM crm.sales_order_status_event e
            JOIN crm.sales_order o ON o.tenant_id=e.tenant_id AND o.id=e.order_id
            JOIN crm.int_canonical_fact f ON f.tenant_id=e.tenant_id AND f.source_id=e.id
                AND f.owner_module='SALES' AND f.source_kind=?
                AND f.subject_id=e.order_id AND f.occurred_at=e.occurred_at
            WHERE e.tenant_id=? AND e.id=? AND e.event_type=?
              AND f.schema_version=2 AND f.recorded_at IS NULL AND f.source_version IS NULL
              AND NOT EXISTS (SELECT 1 FROM crm.sales_order_status_event other
                  WHERE other.tenant_id=e.tenant_id AND other.order_id=e.order_id
                    AND other.event_type=e.event_type AND other.id<>e.id)
            """, rs -> rs.next() ? rs.getObject(1, UUID.class) : null,kind.name(),tenant,eventId,status);
        if (order == null) throw new SecurityException("EVT_SOURCE_DENIED");
        permit.assertCurrent(tenant, recipient);
        return order;
    }
    public record BookedProjection(UUID orderId,java.math.BigDecimal total,String currency,long lineCount){}
    @Transactional(propagation=Propagation.MANDATORY)
    public BookedProjection requireBookedProjection(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,UUID eventId){
        UUID order=requireOrder(permit,tenant,recipient,eventId);
        return requireSealed(permit,tenant,recipient,order);
    }
    public record LifecycleProjection(CanonicalFactKey key,String eventStatus,BookedProjection booked){}
    @Transactional(propagation=Propagation.MANDATORY)
    public LifecycleProjection requireLifecycleProjection(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,CanonicalFactKey key){
        if(key==null||!key.tenantId().equals(tenant)||key.owner()!=CanonicalFactKey.Owner.SALES)
            throw new SecurityException("EVT_SOURCE_DENIED");
        UUID order=requireStatusOrder(permit,tenant,recipient,key.sourceId(),key.kind());
        return new LifecycleProjection(key,key.kind().name().substring(6),requireSealed(permit,tenant,recipient,order));
    }
    public record VerifiedProjection(LifecycleProjection facts,kz.rm.intelligence.CanonicalFactDeliveryService.Envelope envelope){}
    @Transactional(propagation=Propagation.MANDATORY)
    public VerifiedProjection requireVerifiedLifecycle(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,CanonicalFactKey key){
        var facts=requireLifecycleProjection(permit,tenant,recipient,key);
        var envelope=canonical.verifyExistingV2(key);
        permit.assertCurrent(tenant,recipient);
        return new VerifiedProjection(facts,envelope);
    }
    private BookedProjection requireSealed(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,UUID order){
        var result=jdbc.query("""
            SELECT o.id,o.total_amount,o.currency,count(l.id)
            FROM crm.sales_order o JOIN crm.sales_order_line l ON l.tenant_id=o.tenant_id AND l.order_id=o.id
            WHERE o.tenant_id=? AND o.id=? AND o.booked_snapshot_sealed
            GROUP BY o.id,o.total_amount,o.currency
            HAVING bool_and(l.quantity>0 AND l.unit_price_snapshot>=0 AND l.currency=o.currency)
               AND sum(l.quantity*l.unit_price_snapshot)=o.total_amount
            """,rs->rs.next()?new BookedProjection(rs.getObject(1,UUID.class),rs.getBigDecimal(2),
                rs.getString(3).trim(),rs.getLong(4)):null,tenant,order);
        if(result==null)throw new SecurityException("EVT_BOOKED_SOURCE_DENIED");
        permit.assertCurrent(tenant,recipient);
        return result;
    }
}

package kz.rm.sales;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.intelligence.CanonicalFactAppender;
import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** SALES-owned target resolution for an already admitted recipient notification.
 * Never returns order content, grants preview privileges or accepts a client event kind.
 * Caller must first establish recipient ownership of the notification in this transaction.
 */
@Service
public class SalesNotificationTargetReadPort {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final CanonicalFactAppender canonical;

    public SalesNotificationTargetReadPort(JdbcTemplate jdbc,TenantAuthorization authorization,
            CanonicalFactAppender canonical){
        this.jdbc=jdbc;this.authorization=authorization;this.canonical=canonical;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public UUID requirePlacedOrder(VerifiedActor actor,UUID tenant,UUID event){
        if(actor==null||!actor.isNativeSession()||tenant==null||event==null)
            throw new SecurityException("EVT_TARGET_DENIED");
        UUID recipient=actor.userId();
        authorization.requireForCommand(recipient,tenant,DomainPermission.EVT_INBOX_READ);
        authorization.requireForCommand(recipient,tenant,DomainPermission.SALES_ORDER_READ);
        UUID order=jdbc.query("""
            SELECT e.order_id
            FROM crm.sales_order_status_event e
            JOIN crm.sales_order o ON o.tenant_id=e.tenant_id AND o.id=e.order_id
            JOIN crm.int_canonical_fact f ON f.tenant_id=e.tenant_id AND f.source_id=e.id
                AND f.owner_module='SALES' AND f.source_kind='ORDER_PLACED'
                AND f.subject_id=e.order_id AND f.occurred_at=e.occurred_at
            WHERE e.tenant_id=? AND e.id=? AND e.event_type='PLACED'
              AND f.schema_version=2 AND f.recorded_at IS NULL AND f.source_version IS NULL
              AND NOT EXISTS (SELECT 1 FROM crm.sales_order_status_event other
                  WHERE other.tenant_id=e.tenant_id AND other.order_id=e.order_id
                    AND other.event_type='PLACED' AND other.id<>e.id)
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,event);
        if(order==null)throw new SecurityException("EVT_TARGET_DENIED");
        var verified=canonical.verifyExistingV2(new CanonicalFactKey(tenant,
            CanonicalFactKey.Owner.SALES,CanonicalFactKey.Kind.ORDER_PLACED,event));
        if(!order.equals(verified.subject()))throw new SecurityException("EVT_TARGET_DENIED");
        actor.userId();
        return order;
    }
}

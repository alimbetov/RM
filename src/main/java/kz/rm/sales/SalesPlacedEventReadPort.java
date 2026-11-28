package kz.rm.sales;

import kz.rm.iam.EvtPreviewAdmission;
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
    private final JdbcTemplate jdbc;
    public SalesPlacedEventReadPort(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID requireOrder(EvtPreviewAdmission.Permit permit, UUID tenant, UUID recipient, UUID eventId) {
        if (permit == null || eventId == null) throw new SecurityException("EVT_SOURCE_DENIED");
        permit.assertCurrent(tenant, recipient);
        UUID order = jdbc.query("""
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
            """, rs -> rs.next() ? rs.getObject(1, UUID.class) : null, tenant, eventId);
        if (order == null) throw new SecurityException("EVT_SOURCE_DENIED");
        permit.assertCurrent(tenant, recipient);
        return order;
    }
}

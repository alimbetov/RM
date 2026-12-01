package kz.rm.sales;

import java.util.UUID;
import kz.rm.iam.EmployeeResponsibilityProbe;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PickingEmployeeResponsibilityProbe implements EmployeeResponsibilityProbe {
    private final JdbcTemplate jdbc;
    public PickingEmployeeResponsibilityProbe(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Override public Domain domain(){return Domain.QR;}
    @Override
    @Transactional(propagation=Propagation.MANDATORY)
    public long unresolved(UUID tenant,UUID user){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_order o
            JOIN crm.sales_picking_assignment a ON a.tenant_id=o.tenant_id AND a.order_id=o.id
            WHERE o.tenant_id=? AND a.assigned_to=?
              AND o.status NOT IN ('COMPLETED','CANCELLED','REJECTED')
              AND NOT EXISTS(SELECT 1 FROM crm.sales_picking_assignment newer
                WHERE newer.tenant_id=a.tenant_id AND newer.order_id=a.order_id
                  AND newer.assigned_version>a.assigned_version)
            """,Long.class,tenant,user);
    }
}

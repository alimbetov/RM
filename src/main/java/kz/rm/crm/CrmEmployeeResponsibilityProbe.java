package kz.rm.crm;

import java.util.UUID;
import kz.rm.iam.EmployeeResponsibilityProbe;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CrmEmployeeResponsibilityProbe implements EmployeeResponsibilityProbe {
    private final JdbcTemplate jdbc;
    public CrmEmployeeResponsibilityProbe(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Override public Domain domain(){return Domain.CRM;}
    @Override
    @Transactional(propagation=Propagation.MANDATORY)
    public long unresolved(UUID tenant,UUID user){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction
            WHERE tenant_id=? AND responsible_user_id=? AND status='OPEN'
            """,Long.class,tenant,user);
    }
}

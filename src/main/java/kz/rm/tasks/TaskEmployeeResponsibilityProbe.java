package kz.rm.tasks;

import java.util.UUID;
import kz.rm.iam.EmployeeResponsibilityProbe;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskEmployeeResponsibilityProbe implements EmployeeResponsibilityProbe {
    private final JdbcTemplate jdbc;
    public TaskEmployeeResponsibilityProbe(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Override public Domain domain(){return Domain.TASKS;}
    @Override
    @Transactional(propagation=Propagation.MANDATORY)
    public long unresolved(UUID tenant,UUID user){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item
            WHERE tenant_id=? AND assignee_user_id=? AND status NOT IN ('COMPLETED','CANCELLED','ARCHIVED')
            """,Long.class,tenant,user);
    }
}

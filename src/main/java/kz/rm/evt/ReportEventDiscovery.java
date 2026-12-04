package kz.rm.evt;

import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedServiceActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Dormant explicit discovery unit. Reuses EVT service admission and its DB budget.
 * No scheduler, policy activation, recipient enumeration or owner ACK.
 * Each committed discovery is immutable. Rollback leaves the event discoverable.
 */
public final class ReportEventDiscovery {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TransactionTemplate tx;
    public ReportEventDiscovery(JdbcTemplate jdbc,TenantAuthorization authorization,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);
        this.authorization=Objects.requireNonNull(authorization);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Event(UUID eventId,UUID instanceId,String reportCode,OffsetDateTime publishedAt){}
    public Optional<Event> step(VerifiedServiceActor worker,UUID tenant){
        return step(worker,tenant,()->{});
    }
    Optional<Event> step(VerifiedServiceActor worker,UUID tenant,Runnable afterInsert){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_DISCOVERY_OWN_TRANSACTION");
        return Objects.requireNonNull(tx.execute(s->{
            var permit=authorization.requireEvtWorkerDiscovery(worker,tenant);
            permit.assertCurrent(tenant);
            jdbc.execute("SET LOCAL lock_timeout='2s'");
            jdbc.update("INSERT INTO crm.evt_tenant_resource_budget(tenant_id) VALUES(?) ON CONFLICT(tenant_id) DO NOTHING",tenant);
            jdbc.queryForObject("SELECT tenant_id FROM crm.evt_tenant_resource_budget WHERE tenant_id=? FOR UPDATE",UUID.class,tenant);
            if(jdbc.update("""
                UPDATE crm.evt_tenant_resource_budget
                SET discovery_count=CASE WHEN discovery_window<date_trunc('minute',statement_timestamp())
                     THEN 1 ELSE discovery_count+1 END,
                    discovery_window=greatest(discovery_window,date_trunc('minute',statement_timestamp()))
                WHERE tenant_id=? AND (discovery_window<date_trunc('minute',statement_timestamp())
                     OR discovery_count<max_discovery_per_minute)
                """,tenant)!=1)throw new IllegalStateException("EVT_DISCOVERY_BUDGET_EXHAUSTED");
            var next=jdbc.query("""
                SELECT p.event_id,p.instance_id,i.report_code,p.published_at
                FROM reporting.int_report_publication p
                JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
                WHERE p.tenant_id=? AND p.event_type='REPORT_PUBLISHED' AND p.format_code='XLSX'
                  AND i.report_code='RM-R02'
                  AND NOT EXISTS(SELECT 1 FROM reporting.int_report_event_discovery d
                    WHERE d.tenant_id=p.tenant_id AND d.event_id=p.event_id)
                ORDER BY p.published_at,p.event_id LIMIT 1
                """,rs->rs.next()?new Event(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                   rs.getString(3),rs.getObject(4,OffsetDateTime.class)):null,tenant);
            if(next==null){permit.assertCurrent(tenant);return Optional.empty();}
            if(jdbc.update("""
                INSERT INTO reporting.int_report_event_discovery(tenant_id,event_id,worker_id)
                VALUES(?,?,?)
                """,tenant,next.eventId(),worker.accountId())!=1)
                throw new IllegalStateException("REPORT_DISCOVERY_INSERT");
            afterInsert.run();
            permit.assertCurrent(tenant);
            return Optional.of(next);
        }));
    }
}

package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.*;

@Service
public class ReportWorkerAdmission {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TransactionTemplate tx;
    public ReportWorkerAdmission(JdbcTemplate jdbc,TenantAuthorization authorization,PlatformTransactionManager manager){
        this.jdbc=jdbc;this.authorization=authorization;
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    private record Request(UUID owner,long calendar,LocalDate month,String key,String scope,String digest){}
    /** No user principal is created. Permit is exact-job and exact-attempt only. */
    public static final class Permit {
        private final ReportWorkerAdmission admission;
        private final VerifiedServiceActor worker;
        private final UUID tenant,instance,run;
        private final long token;
        private final Request request;
        private Permit(ReportWorkerAdmission admission,VerifiedServiceActor worker,UUID tenant,UUID instance,UUID run,long token,Request request){
            this.admission=admission;this.worker=worker;this.tenant=tenant;this.instance=instance;this.run=run;this.token=token;this.request=request;
        }
        public UUID tenant(){return tenant;}
        public UUID instance(){return instance;}
        public UUID run(){return run;}
        public long token(){return token;}
        public UUID requester(){worker.accountId();return request.owner();}
        public long calendar(){return request.calendar();}
        public LocalDate month(){return request.month();}
        public String key(){return request.key();}
        public String scope(){return request.scope();}
        public String digest(){return request.digest();}
        public void assertCurrent(UUID expectedTenant,UUID expectedInstance){
            if(!tenant.equals(expectedTenant)||(expectedInstance!=null&&!instance.equals(expectedInstance)))
                throw new SecurityException("REPORT_WORKER_REQUEST_SCOPE");
            admission.assertCurrent(this);
        }
    }
    private void ownTransaction(){
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("REPORT_WORKER_OWN_TRANSACTION");
    }
    private void limits(){
        jdbc.execute("SET LOCAL lock_timeout='2s'");
        jdbc.execute("SET LOCAL statement_timeout='15s'");
    }
    private Request request(UUID tenant,UUID instance){
        var row=jdbc.query("""
            SELECT p.requester_id,p.calendar_version,p.last_closed_month,i.idempotency_key,i.scope_digest,i.request_digest
            FROM reporting.int_report_request_provenance p JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
            WHERE p.tenant_id=? AND p.instance_id=? AND i.report_code='RM-R02' AND i.template_version='1'
            """,rs->rs.next()?new Request(rs.getObject(1,UUID.class),rs.getLong(2),rs.getObject(3,LocalDate.class),
                rs.getString(4),rs.getString(5),rs.getString(6)):null,tenant,instance);
        if(row==null)throw new SecurityException("REPORT_WORKER_REQUEST_SCOPE");
        return row;
    }
    private void authorize(VerifiedServiceActor worker,UUID tenant,Request request){
        worker.requirePurpose(VerifiedServiceActor.Purpose.REPORT_EXECUTION);
        UUID id=worker.accountId();
        // Both accounts before the workspace, following the existing IAM lock order.
        authorization.lockAccountsForWrite(id,request.owner());
        authorizeWorker(worker,tenant);
        for(var grant:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.SALES_ORDER_READ,
            DomainPermission.FILES_UPLOAD,DomainPermission.FILES_READ,DomainPermission.FILES_ATTACH))
            authorization.requireForCommand(request.owner(),tenant,grant);
        worker.accountId();
    }
    private void authorizeWorker(VerifiedServiceActor worker,UUID tenant){
        worker.requirePurpose(VerifiedServiceActor.Purpose.REPORT_EXECUTION);
        UUID id=worker.accountId();
        authorization.lockActorAndTenant(id,tenant);
        if(!Boolean.TRUE.equals(jdbc.query("""
            SELECT enabled FROM public.iam_report_worker_scope WHERE account_id=? AND tenant_id=? FOR SHARE
            """,rs->rs.next()&&rs.getBoolean(1),id,tenant)))
            throw new SecurityException("REPORT_WORKER_SCOPE_DENIED");
        // Match the existing EVT and intraday workload admission: fence the
        // organization state as well as account, workspace and worker scope.
        if(jdbc.query("""
            SELECT o.id FROM public.org_organization o JOIN public.iam_workspace w ON w.organization_id=o.id
            WHERE w.id=? AND o.status='ACTIVE' FOR SHARE OF o NOWAIT
            """,(rs,n)->rs.getObject(1,UUID.class),tenant).isEmpty())
            throw new SecurityException("REPORT_WORKER_ORG_DENIED");
        boolean valid=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.iam_user_account u
              JOIN public.iam_workspace w ON w.id=?
              JOIN public.org_organization o ON o.id=w.organization_id
              JOIN public.iam_org_membership m ON m.organization_id=o.id AND m.user_id=u.id
              JOIN public.iam_tenant_rbac_config cfg ON cfg.tenant_id=w.id
              WHERE u.id=? AND u.external_subject=? AND u.status='ACTIVE' AND u.principal_kind='SERVICE'
                AND w.kind='ORGANIZATION' AND w.status='ACTIVE' AND o.status='ACTIVE'
                AND m.role='MEMBER' AND m.status='ACTIVE' AND cfg.enforced
                AND NOT EXISTS(SELECT 1 FROM public.iam_global_role_assignment g WHERE g.user_id=u.id AND g.revoked_at IS NULL)
                AND NOT EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                  JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                  WHERE a.user_id=u.id AND r.active))
            """,Boolean.class,tenant,id,worker.subject()));
        if(!valid)throw new SecurityException("REPORT_WORKER_SCOPE_DENIED");
        worker.accountId();
    }
    /** Bounded discovery only within a currently admitted workload tenant.
     * The caller rotates the cursor so a revoked owner cannot starve other requests. */
    public List<UUID> candidates(VerifiedServiceActor worker,UUID tenant,UUID after,int limit){
        ownTransaction();
        if(worker==null||tenant==null||limit<1||limit>16)throw new IllegalArgumentException("REPORT_WORKER_DISCOVERY_LIMIT");
        return Objects.requireNonNull(tx.execute(status->{
            limits();authorizeWorker(worker,tenant);
            return jdbc.query("""
                SELECT p.instance_id FROM reporting.int_report_request_provenance p
                JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
                LEFT JOIN reporting.int_report_execution e USING(tenant_id,instance_id)
                WHERE p.tenant_id=? AND i.report_code='RM-R02' AND i.template_version='1'
                  AND (CAST(? AS uuid) IS NULL OR p.instance_id>?)
                  AND (e.token IS NULL OR (e.token<5 AND (e.state='PENDING'
                    OR (e.state='RUNNING' AND e.lease_until<=clock_timestamp()))))
                  AND NOT EXISTS(SELECT 1 FROM reporting.int_report_publication x
                    WHERE x.tenant_id=p.tenant_id AND x.instance_id=p.instance_id)
                  AND NOT EXISTS(SELECT 1 FROM reporting.int_report_file_intent f JOIN crm.file_object o
                    ON o.tenant_id=f.tenant_id AND o.id=f.file_id
                    WHERE f.tenant_id=p.tenant_id AND f.instance_id=p.instance_id AND o.state='REJECTED')
                ORDER BY p.instance_id LIMIT ?
                """,(rs,n)->rs.getObject(1,UUID.class),tenant,after,after,limit);
        }));
    }
    public Optional<Permit> claim(VerifiedServiceActor worker,UUID tenant,UUID instance,int seconds){
        ownTransaction();
        Objects.requireNonNull(worker);Objects.requireNonNull(tenant);Objects.requireNonNull(instance);
        worker.requirePurpose(VerifiedServiceActor.Purpose.REPORT_EXECUTION);
        if(seconds<60||seconds>900)throw new IllegalArgumentException("REPORT_WORKER_LEASE");
        return Objects.requireNonNull(tx.execute(status->{
            limits();
            var request=request(tenant,instance);
            authorize(worker,tenant,request);
            if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?)
                    OR EXISTS(SELECT 1 FROM reporting.int_report_file_intent f JOIN crm.file_object o
                        ON o.tenant_id=f.tenant_id AND o.id=f.file_id
                        WHERE f.tenant_id=? AND f.instance_id=? AND o.state='REJECTED')
                """,Boolean.class,tenant,instance,tenant,instance)))return Optional.empty();
            UUID run=UUID.randomUUID();
            var token=jdbc.query("""
                INSERT INTO reporting.int_report_execution(tenant_id,instance_id,worker_id,run_id,token,state,lease_until)
                VALUES(?,?,?,?,1,'RUNNING',clock_timestamp()+make_interval(secs=>?))
                ON CONFLICT(tenant_id,instance_id) DO UPDATE SET worker_id=EXCLUDED.worker_id,
                  run_id=EXCLUDED.run_id,token=int_report_execution.token+1,state='RUNNING',lease_until=EXCLUDED.lease_until
                WHERE int_report_execution.token<5 AND (int_report_execution.state='PENDING' OR
                  (int_report_execution.state='RUNNING' AND int_report_execution.lease_until<=clock_timestamp()))
                RETURNING token
                """,rs->rs.next()?rs.getLong(1):null,tenant,instance,worker.accountId(),run,seconds);
            if(token==null)return Optional.empty();
            var permit=new Permit(this,worker,tenant,instance,run,token,request);
            permit.assertCurrent(tenant,instance);
            return Optional.of(permit);
        }));
    }
    private void assertCurrent(Permit p){
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new SecurityException("REPORT_WORKER_TRANSACTION_REQUIRED");
        if(!p.request.equals(request(p.tenant,p.instance)))throw new SecurityException("REPORT_WORKER_BINDING_CHANGED");
        authorize(p.worker,p.tenant,p.request);
        var fenced=jdbc.query("""
            SELECT token FROM reporting.int_report_execution WHERE tenant_id=? AND instance_id=?
              AND worker_id=? AND run_id=? AND token=? AND state='RUNNING' AND lease_until>clock_timestamp()
            FOR UPDATE
            """,rs->rs.next()?rs.getLong(1):null,p.tenant,p.instance,p.worker.accountId(),p.run,p.token);
        if(fenced==null)throw new SecurityException("REPORT_WORKER_LEASE_LOST");
    }
    public void finish(Permit p,boolean completed){
        ownTransaction();
        tx.executeWithoutResult(status->{
            limits();p.assertCurrent(p.tenant,p.instance);
            boolean published=Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?)
                """,Boolean.class,p.tenant,p.instance));
            if(completed&&!published)throw new IllegalStateException("REPORT_WORKER_PUBLICATION_REQUIRED");
            if(jdbc.update("""
                UPDATE reporting.int_report_execution SET state=?,lease_until=NULL
                WHERE tenant_id=? AND instance_id=? AND run_id=? AND token=? AND state='RUNNING'
                """,published?"COMPLETED":"FAILED",p.tenant,p.instance,p.run,p.token)!=1)
                throw new SecurityException("REPORT_WORKER_LEASE_LOST");
        });
    }
}

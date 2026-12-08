package kz.rm.intelligence;

import kz.rm.files.TrustedReportUpload;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Dormant owner-side execution of a previously registered R02 request.
 * Requires a freshly verified non-Native human principal; never turns
 * requester_id into a credential or carries a Native actor across transactions.
 * Existing dataset, file and publication owners retain their lease fences.
 * No scheduler, workload delegation, HTTP or production admission.
 */
final class RegisteredReportExecution {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final AuthorizedAnalyticalReadService reader;
    private final SalesReportMaterializer materializer;
    private final TransactionTemplate tx;

    RegisteredReportExecution(JdbcTemplate jdbc,TenantAuthorization authorization,
                              AuthorizedAnalyticalReadService reader,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);
        this.authorization=Objects.requireNonNull(authorization);
        this.reader=Objects.requireNonNull(reader);
        materializer=new SalesReportMaterializer(reader,jdbc,manager);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }

    private record Request(String key,long calendar,LocalDate month,String scope,String digest){}

    private Request admit(VerifiedActor actor,UUID tenant,UUID instance){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_EXECUTION_OWN_TRANSACTION");
        if(actor==null||actor.isNativeSession()||tenant==null||instance==null)
            throw new SecurityException("REPORT_EXECUTION_DENIED");
        return Objects.requireNonNull(tx.execute(status->{
            jdbc.execute("SET LOCAL lock_timeout = '2s'");
            jdbc.execute("SET LOCAL statement_timeout = '15s'");
            UUID user=actor.userId();
            for(var grant:java.util.List.of(DomainPermission.REPORT_GENERATE,DomainPermission.SALES_ORDER_READ,
                    DomainPermission.FILES_UPLOAD,DomainPermission.FILES_READ,DomainPermission.FILES_ATTACH))
                authorization.requireForCommand(user,tenant,grant);
            if(!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.iam_user_account
                  WHERE id=? AND status='ACTIVE' AND principal_kind='HUMAN')
                """,Boolean.class,user)))
                throw new SecurityException("REPORT_EXECUTION_DENIED");
            var request=jdbc.query("""
                SELECT i.idempotency_key,p.calendar_version,p.last_closed_month,i.scope_digest,i.request_digest
                FROM reporting.int_report_instance i
                JOIN reporting.int_report_request_provenance p USING(tenant_id,instance_id)
                WHERE i.tenant_id=? AND i.instance_id=? AND p.requester_id=?
                  AND i.report_code='RM-R02' AND i.template_version='1'
                """,rs->rs.next()?new Request(rs.getString(1),rs.getLong(2),rs.getObject(3,LocalDate.class),
                    rs.getString(4),rs.getString(5)):null,tenant,instance,user);
            if(request==null)throw new SecurityException("REPORT_EXECUTION_DENIED");
            var policy=reader.admitAccountingPolicy(actor,tenant);
            var queries=SalesReportMaterializer.requestQueries(request.calendar(),request.month(),policy);
            reader.admitReportRecovery(actor,tenant,queries);
            String scope=ReportSourceManifest.scopeDigest(tenant,queries);
            if(!scope.equals(request.scope())||
                !SalesReportMaterializer.requestDigest(user,scope,policy).equals(request.digest()))
                throw new SecurityException("REPORT_EXECUTION_BINDING_CHANGED");
            actor.userId();
            return request;
        }));
    }

    TrustedReportFile prepare(VerifiedActor actor,UUID tenant,UUID instance){
        var request=admit(actor,tenant,instance);
        var report=materializer.prepareFile(actor,tenant,request.calendar(),request.month(),request.key());
        if(!instance.equals(report.instance()))throw new SecurityException("REPORT_EXECUTION_BINDING_CHANGED");
        return report;
    }

    ReportPublicationCommit.Receipt execute(VerifiedActor actor,UUID tenant,UUID instance,
            TrustedReportUpload uploader,ReportPublicationLifecycle publication,UUID worker)throws IOException{
        Objects.requireNonNull(uploader);Objects.requireNonNull(publication);Objects.requireNonNull(worker);
        var report=prepare(actor,tenant,instance);
        return publication.uploadAndPublish(actor,report,uploader,worker);
    }
}

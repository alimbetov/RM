package kz.rm.intelligence;

import kz.rm.files.ReportFilePublicationGate;
import kz.rm.files.TrustedReportUpload;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/** Dormant R02 owner orchestration; one logical XLSX consumer per instance.
 * No scheduler, API, bean or automatic activation. */
public final class ReportPublicationLifecycle {
    private final JdbcTemplate jdbc;
    private final ReportFilePublicationGate gate;
    private final ReportPublicationCommit commit;
    private final TransactionTemplate tx;
    public ReportPublicationLifecycle(JdbcTemplate jdbc,ReportFilePublicationGate gate,
                                      PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);this.gate=Objects.requireNonNull(gate);
        commit=new ReportPublicationCommit(jdbc,gate,manager);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Claim(UUID consumer,UUID worker,long token){}
    public ReportPublicationCommit.Receipt uploadAndPublish(VerifiedActor actor,TrustedReportFile report,
        TrustedReportUpload upload,UUID worker)throws IOException{
        return uploadAndPublishAuthorized(ReportExecutionAuthority.human(actor),report,upload,worker);
    }
    public ReportPublicationCommit.Receipt uploadAndPublishAuthorized(ReportExecutionAuthority actor,TrustedReportFile report,
        TrustedReportUpload upload,UUID worker)throws IOException{
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_PUBLICATION_OWN_TRANSACTION");
        var file=upload.uploadAuthorized(actor,report);
        return publishUploadedAuthorized(actor,report,file.fileId(),worker);
    }
    public ReportPublicationCommit.Receipt publishUploaded(VerifiedActor actor,TrustedReportFile report,UUID file,UUID worker)throws IOException{
        return publishUploadedAuthorized(ReportExecutionAuthority.human(actor),report,file,worker);
    }
    private ReportPublicationCommit.Receipt publishUploadedAuthorized(ReportExecutionAuthority actor,TrustedReportFile report,
        UUID file,UUID worker)throws IOException{
        Claim claim=claimAuthorized(actor,report,file,worker);
        return commit.publishAuthorized(actor,report,file,claim.consumer(),claim.worker(),claim.token());
    }
    public Claim claim(VerifiedActor actor,TrustedReportFile report,UUID file,UUID worker){
        return claimAuthorized(ReportExecutionAuthority.human(actor),report,file,worker);
    }
    private Claim claimAuthorized(ReportExecutionAuthority actor,TrustedReportFile report,UUID file,UUID worker){
        Objects.requireNonNull(worker);Objects.requireNonNull(file);
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_PUBLICATION_OWN_TRANSACTION");
        return Objects.requireNonNull(tx.execute(s->{
            // IAM and immutable selected-instance admission before consumer mutation.
            gate.admitReceiptReplayAuthorized(actor,report);
            var previous=jdbc.query("""
                SELECT consumer_id,worker_id,consumer_token FROM reporting.int_report_publication
                WHERE tenant_id=? AND instance_id=? AND format_code='XLSX' AND file_id=? AND content_digest=?
                """,rs->rs.next()?new Claim(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getLong(3)):null,
                report.tenant(),report.instance(),file,report.sha256());
            if(previous!=null)return previous;
            if(!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reporting.int_report_file_intent
                WHERE tenant_id=? AND instance_id=? AND dataset_id=? AND format_code='XLSX'
                  AND file_id=? AND requester_id=? AND content_digest=?)
                """,Boolean.class,report.tenant(),report.instance(),report.dataset(),file,actor.requesterId(),report.sha256())))
                throw new SecurityException("REPORT_PUBLICATION_INTENT");
            UUID consumer=report.instance();
            jdbc.update("""
                INSERT INTO reporting.int_report_consumer(tenant_id,instance_id,consumer_id,dataset_id,staging_date)
                VALUES(?,?,?,?,?) ON CONFLICT(tenant_id,instance_id,consumer_id) DO NOTHING
                """,report.tenant(),report.instance(),consumer,report.dataset(),report.stagingDate());
            var active=jdbc.query("""
                SELECT token FROM reporting.int_report_consumer
                WHERE tenant_id=? AND instance_id=? AND consumer_id=? AND dataset_id=? AND staging_date=?
                  AND state='ACTIVE' AND lease_owner=? AND lease_until>clock_timestamp()
                FOR UPDATE
                """,rs->rs.next()?rs.getLong(1):null,report.tenant(),report.instance(),consumer,
                report.dataset(),report.stagingDate(),worker);
            if(active!=null)return new Claim(consumer,worker,active);
            var token=jdbc.query("""
                UPDATE reporting.int_report_consumer SET state='ACTIVE',token=token+1,
                  lease_owner=?,lease_until=clock_timestamp()+interval '5 minutes'
                WHERE tenant_id=? AND instance_id=? AND consumer_id=? AND dataset_id=? AND staging_date=?
                  AND (state='REGISTERED' OR (state='ACTIVE' AND lease_until<=clock_timestamp()))
                RETURNING token
                """,rs->rs.next()?rs.getLong(1):null,worker,report.tenant(),report.instance(),consumer,
                report.dataset(),report.stagingDate());
            if(token==null)throw new SecurityException("REPORT_PUBLICATION_CONSUMER_BUSY");
            return new Claim(consumer,worker,token);
        }));
    }
}

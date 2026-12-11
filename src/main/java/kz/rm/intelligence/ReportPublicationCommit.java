package kz.rm.intelligence;

import kz.rm.files.ReportFilePublicationGate;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/**
 * P4.2 candidate, deliberately not a Spring bean or transport entrypoint.
 * Owner publication + immutable owner event receipt in one PostgreSQL transaction.
 * No EVT delivery, catalog, ACK, retention or scheduler activation.
 */
public final class ReportPublicationCommit {
    private final JdbcTemplate jdbc;
    private final ReportFilePublicationGate gate;
    private final TransactionTemplate tx;

    public ReportPublicationCommit(JdbcTemplate jdbc, ReportFilePublicationGate gate,
                                   PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);this.gate=Objects.requireNonNull(gate);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Receipt(UUID instanceId,UUID consumerId,UUID fileId,UUID attachmentId,
                          UUID eventId,String sha256){}

    public Receipt publish(VerifiedActor actor,TrustedReportFile report,UUID file,UUID consumer,UUID worker,long token)throws IOException{
        return publishAuthorized(ReportExecutionAuthority.human(actor),report,file,consumer,worker,token);
    }
    public Receipt publishAuthorized(ReportExecutionAuthority actor,TrustedReportFile report,UUID file,
                           UUID consumer,UUID worker,long token)throws IOException{
        Objects.requireNonNull(report);Objects.requireNonNull(file);
        Objects.requireNonNull(consumer);Objects.requireNonNull(worker);
        if(token<1)throw new IllegalArgumentException("REPORT_PUBLICATION_TOKEN");
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_PUBLICATION_OWN_TRANSACTION");
        Receipt prior=tx.execute(s->replay(actor,report,file,consumer,worker,token));
        if(prior!=null)return prior;
        ReportFilePublicationGate.Evidence proof;
        try{proof=gate.verifyAuthorized(actor,report,file);}
        catch(SecurityException ex){
            if(!"REPORT_FILE_PUBLICATION_ALREADY_BOUND".equals(ex.getMessage()))throw ex;
            Receipt raced=tx.execute(s->replay(actor,report,file,consumer,worker,token));
            if(raced==null)throw ex;
            return raced;
        }
        return Objects.requireNonNull(tx.execute(s->{
            var permit=gate.admitAuthorized(actor,proof);
            Receipt existing=find(report,file,consumer,worker,token);
            if(existing!=null)return existing;
            var locked=jdbc.query("""
                SELECT consumer_id FROM reporting.int_report_consumer
                 WHERE tenant_id=? AND instance_id=? AND consumer_id=? AND dataset_id=?
                   AND staging_date=? AND state='ACTIVE' AND lease_owner=? AND token=?
                   AND lease_until>clock_timestamp()
                 FOR UPDATE
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,report.tenant(),
                report.instance(),consumer,report.dataset(),report.stagingDate(),worker,token);
            if(!consumer.equals(locked))throw new SecurityException("REPORT_PUBLICATION_CONSUMER_FENCE");
            UUID attachment=gate.attachForPublication(permit,consumer,worker,token);
            UUID event=UUID.randomUUID();
            if(jdbc.update("""
                UPDATE reporting.int_report_consumer
                   SET state='PUBLISHED_PENDING_ACK',lease_owner=NULL,lease_until=NULL,
                       publication_digest=?,published_at=clock_timestamp()
                 WHERE tenant_id=? AND instance_id=? AND consumer_id=? AND dataset_id=?
                   AND staging_date=? AND state='ACTIVE' AND lease_owner=? AND token=?
                   AND lease_until>clock_timestamp()
                """,report.sha256(),report.tenant(),report.instance(),consumer,report.dataset(),
                report.stagingDate(),worker,token)!=1)
                throw new SecurityException("REPORT_PUBLICATION_CONSUMER_FENCE");
            if(jdbc.update("""
                INSERT INTO reporting.int_report_publication
                  (tenant_id,instance_id,format_code,consumer_id,file_id,attachment_id,
                   event_id,worker_id,consumer_token,content_digest,published_at)
                SELECT tenant_id,instance_id,'XLSX',consumer_id,?,?,?,?,?,publication_digest,published_at
                  FROM reporting.int_report_consumer
                 WHERE tenant_id=? AND instance_id=? AND consumer_id=?
                """,file,attachment,event,worker,token,report.tenant(),report.instance(),consumer)!=1)
                throw new IllegalStateException("REPORT_PUBLICATION_RECEIPT_INSERT");
            actor.assertCurrent(report.tenant(),report.instance());
            return new Receipt(report.instance(),consumer,file,attachment,event,report.sha256());
        }));
    }
    private Receipt replay(ReportExecutionAuthority actor,TrustedReportFile report,UUID file,UUID consumer,UUID worker,long token){
        gate.admitReceiptReplayAuthorized(actor,report);
        return find(report,file,consumer,worker,token);
    }
    private Receipt find(TrustedReportFile report,UUID file,UUID consumer,UUID worker,long token){
        return jdbc.query("""
            SELECT p.consumer_id,p.file_id,p.attachment_id,p.event_id,p.content_digest,
                   p.worker_id,p.consumer_token
              FROM reporting.int_report_publication p
             WHERE p.tenant_id=? AND p.instance_id=? AND p.format_code='XLSX'
            """,rs->{
            if(!rs.next())return null;
            if(!consumer.equals(rs.getObject(1,UUID.class))||!file.equals(rs.getObject(2,UUID.class))
                ||!report.sha256().equals(rs.getString(5))||!worker.equals(rs.getObject(6,UUID.class))
                ||token!=rs.getLong(7))throw new SecurityException("REPORT_PUBLICATION_REPLAY_CONFLICT");
            return new Receipt(report.instance(),consumer,file,rs.getObject(3,UUID.class),
                rs.getObject(4,UUID.class),report.sha256());
        },report.tenant(),report.instance());
    }
}

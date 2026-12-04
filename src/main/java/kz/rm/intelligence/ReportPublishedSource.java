package kz.rm.intelligence;

import kz.rm.files.ReportFilePublicationGate;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.Objects;
import java.util.Optional;

/** Typed owner-source candidate for a later admitted EVT adapter.
 * No raw payload, storage pointer, recipient selection or delivery capability.
 * Requester-only recovery; deliberately not a bean or tenant-wide event reader. */
public final class ReportPublishedSource {
    private final JdbcTemplate jdbc;
    private final ReportFilePublicationGate gate;
    private final TransactionTemplate tx;
    public ReportPublishedSource(JdbcTemplate jdbc,ReportFilePublicationGate gate,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);this.gate=Objects.requireNonNull(gate);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Published(UUID tenantId,UUID eventId,UUID instanceId,String reportCode,
                            String format,OffsetDateTime occurredAt){
        public String eventType(){return "REPORT_PUBLISHED";}
        public int schemaVersion(){return 1;}
    }
    public Optional<Published> find(VerifiedActor actor,TrustedReportFile report,UUID event){
        Objects.requireNonNull(event);
        return Objects.requireNonNull(tx.execute(s->{
            gate.admitReceiptReplay(actor,report);
            return jdbc.query("""
                SELECT p.event_id,p.instance_id,i.report_code,p.format_code,p.published_at
                FROM reporting.int_report_publication p
                JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
                JOIN crm.file_object f ON f.tenant_id=p.tenant_id AND f.id=p.file_id
                WHERE p.tenant_id=? AND p.instance_id=? AND p.event_id=? AND p.content_digest=?
                  AND f.state='AVAILABLE' AND f.scan_status='CLEAN'
                """,rs->rs.next()?Optional.of(new Published(report.tenant(),rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),rs.getObject(5,OffsetDateTime.class)))
                :Optional.<Published>empty(),report.tenant(),report.instance(),event,report.sha256());
        }));
    }
}

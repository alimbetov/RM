package kz.rm.evt;

import kz.rm.files.PublishedReportAccess;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.iam.NativeSessionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Dormant recipient-initiated in-app receipt qualification candidate.
 * No worker impersonation, broadcast, external delivery, or analytical fact.
 * A receipt acknowledges this recipient's observation only, not owner retention ACK.
 * New account/membership generations never resurrect an earlier receipt.
 */
public final class ReportEventReceiptService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final PublishedReportAccess access;
    private final TransactionTemplate tx;
    public ReportEventReceiptService(JdbcTemplate jdbc,TenantAuthorization authorization,
            PublishedReportAccess access,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);this.authorization=Objects.requireNonNull(authorization);
        this.access=Objects.requireNonNull(access);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Receipt(UUID eventId,UUID instanceId){}
    private record Generation(long membership,long account){}
    private void outside(){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_EVENT_OWN_TRANSACTION");
    }
    public Optional<Receipt> acknowledge(VerifiedActor actor,UUID tenant,UUID event){
        outside();
        return Objects.requireNonNull(tx.execute(s->admit(actor,tenant,event)));
    }
    public Optional<Receipt> acknowledgeNative(NativeSessionService sessions,String token,UUID tenant,UUID event){
        outside();
        return sessions.withActorReadCommitted(token,actor->admit(actor,tenant,event));
    }
    private Optional<Receipt> admit(VerifiedActor actor,UUID tenant,UUID event){
        UUID recipient=actor.userId();
        authorization.requireForCommand(recipient,tenant,DomainPermission.EVT_INBOX_READ);
        var ready=access.eventInCurrentTransaction(actor,tenant,event);
        if(ready.isEmpty())return Optional.empty();
        Generation current=jdbc.query("""
            SELECT m.row_version,u.row_version FROM public.iam_workspace w
            JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
            JOIN public.iam_user_account u ON u.id=m.user_id
            WHERE w.id=? AND u.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
              AND m.status='ACTIVE' AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
            """,rs->rs.next()?new Generation(rs.getLong(1),rs.getLong(2)):null,tenant,recipient);
        if(current==null)throw new SecurityException("REPORT_EVENT_RECIPIENT_DENIED");
        jdbc.update("""
            INSERT INTO reporting.int_report_event_receipt
            (tenant_id,event_id,recipient_id,membership_version,account_version)
            VALUES(?,?,?,?,?) ON CONFLICT(tenant_id,event_id,recipient_id) DO NOTHING
            """,tenant,event,recipient,current.membership(),current.account());
        Generation stored=jdbc.query("""
            SELECT membership_version,account_version FROM reporting.int_report_event_receipt
            WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """,rs->rs.next()?new Generation(rs.getLong(1),rs.getLong(2)):null,tenant,event,recipient);
        if(!current.equals(stored))return Optional.empty();
        actor.userId();
        return Optional.of(new Receipt(event,ready.orElseThrow().report().instanceId()));
    }
}

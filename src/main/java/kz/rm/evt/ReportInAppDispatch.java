package kz.rm.evt;

import kz.rm.files.PublishedReportAccess;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Bounded manual qualification adapter for REPORT_PUBLISHED, R02 XLSX only.
 * Explicit recipient per event. No generic rule activation or service-worker escalation.
 * In-app row is the effect AND receipt; no remote I/O or lease needed.
 * Not a bean, HTTP route, scheduler or retention permit.
 */
public final class ReportInAppDispatch {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization auth;
    private final PublishedReportAccess access;
    private final TransactionTemplate tx;
    public ReportInAppDispatch(JdbcTemplate jdbc,TenantAuthorization auth,PublishedReportAccess access,
            PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);this.auth=Objects.requireNonNull(auth);
        this.access=Objects.requireNonNull(access);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Notification(UUID eventId,UUID instanceId,String kind){}
    private record Generation(long membership,long account){}
    private void outside(){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_DISPATCH_OWN_TRANSACTION");
    }
    private void operator(VerifiedActor actor,UUID tenant,UUID recipient){
        // Account-first ordering, all participants before workspace/policy locks.
        auth.requireEvtPolicyManage(actor,tenant,Set.of(recipient));
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.EVT_INAPP_QUALIFY);
        requireRecipient(recipient,tenant);
    }
    private void requireRecipient(UUID recipient,UUID tenant){
        for(var p: new DomainPermission[]{DomainPermission.EVT_INBOX_READ,DomainPermission.REPORT_READ,
                DomainPermission.FILES_READ,DomainPermission.SALES_ORDER_READ})
            auth.requireForCommand(recipient,tenant,p);
    }
    private Generation generation(UUID tenant,UUID recipient){
        return jdbc.query("""
            SELECT m.row_version,u.row_version FROM public.iam_workspace w
            JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
            JOIN public.iam_user_account u ON u.id=m.user_id
            WHERE w.id=? AND u.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
              AND m.status='ACTIVE' AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
            """,rs->rs.next()?new Generation(rs.getLong(1),rs.getLong(2)):null,tenant,recipient);
    }
    private Generation pinned(UUID tenant,UUID event,UUID recipient){
        return jdbc.query("""
            SELECT membership_version,account_version FROM reporting.int_report_dispatch
            WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """,rs->rs.next()?new Generation(rs.getLong(1),rs.getLong(2)):null,tenant,event,recipient);
    }
    private PublishedReportAccess.ReadyEvent source(VerifiedActor actor,UUID tenant,UUID event){
        return access.eventInCurrentTransaction(actor,tenant,event)
            .orElseThrow(()->new SecurityException("REPORT_EVENT_UNAVAILABLE"));
    }
    /** Explicit per-event qualification approval. Same key never changes generation. */
    public boolean approve(VerifiedActor actor,UUID tenant,UUID event,UUID recipient){
        outside();
        return Boolean.TRUE.equals(tx.execute(s->{
            operator(actor,tenant,recipient);
            source(actor,tenant,event);
            Generation g=generation(tenant,recipient);
            if(g==null)throw new SecurityException("REPORT_RECIPIENT_UNAVAILABLE");
            if(!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reporting.int_report_event_discovery WHERE tenant_id=? AND event_id=?)
                """,Boolean.class,tenant,event)))throw new SecurityException("REPORT_EVENT_NOT_DISCOVERED");
            jdbc.update("""
                INSERT INTO reporting.int_report_dispatch
                (tenant_id,event_id,recipient_id,membership_version,account_version,approved_by)
                VALUES(?,?,?,?,?,?) ON CONFLICT(tenant_id,event_id,recipient_id) DO NOTHING
                """,tenant,event,recipient,g.membership(),g.account(),actor.userId());
            actor.userId();
            return g.equals(pinned(tenant,event,recipient));
        }));
    }
    public Optional<Notification> deliver(VerifiedActor actor,UUID tenant,UUID event,UUID recipient){
        return deliver(actor,tenant,event,recipient,()->{});
    }
    Optional<Notification> deliver(VerifiedActor actor,UUID tenant,UUID event,UUID recipient,Runnable afterEffect){
        outside();
        return Objects.requireNonNull(tx.execute(s->{
            operator(actor,tenant,recipient);
            var ready=source(actor,tenant,event);
            Generation g=generation(tenant,recipient);
            if(g==null||!g.equals(pinned(tenant,event,recipient)))return Optional.empty();
            jdbc.update("""
                INSERT INTO reporting.int_report_inapp(tenant_id,event_id,recipient_id)
                VALUES(?,?,?) ON CONFLICT(tenant_id,event_id,recipient_id) DO NOTHING
                """,tenant,event,recipient);
            afterEffect.run();
            actor.userId();
            return Optional.of(new Notification(event,ready.report().instanceId(),"REPORT_READY"));
        }));
    }
    /** Recipient reads only own delivered effect, under fresh grants and generation. */
    public Optional<Notification> read(VerifiedActor actor,UUID tenant,UUID event){
        outside();
        return Objects.requireNonNull(tx.execute(s->readAdmitted(actor,tenant,event)));
    }
    public Optional<Notification> readNative(kz.rm.iam.NativeSessionService sessions,String token,UUID tenant,UUID event){
        outside();
        return sessions.withActorReadCommitted(token,actor->readAdmitted(actor,tenant,event));
    }
    private Optional<Notification> readAdmitted(VerifiedActor actor,UUID tenant,UUID event){
        UUID recipient=actor.userId();
        requireRecipient(recipient,tenant);
        Generation g=generation(tenant,recipient);
        if(g==null||!g.equals(pinned(tenant,event,recipient)))return Optional.empty();
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM reporting.int_report_inapp WHERE tenant_id=? AND event_id=? AND recipient_id=?)
            """,Boolean.class,tenant,event,recipient)))return Optional.empty();
        return access.eventInCurrentTransaction(actor,tenant,event)
            .map(ready->new Notification(event,ready.report().instanceId(),"REPORT_READY"));
    }
}

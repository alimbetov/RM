package kz.rm.evt;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;
import java.util.UUID;

/** Explicit human-driven, tenant-scoped simulation only. Adapted from Collectra
 * claim/state/retry contracts and RM's fenced PostgreSQL worker. No scheduler,
 * transport, provider, notification inbox, raw message payload or runtime grant.
 */
@Service
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED,timeout=30)
class EvtSimulationService {
    enum Result { ACCEPTED, RETRYABLE, PERMANENT, UNKNOWN }
    enum State { PENDING, LEASED, SIMULATED, DEAD, UNKNOWN }
    record Claim(UUID tenant,UUID intent,UUID token,int attempt) {}
    private record Row(UUID id,int attempt,State state) {}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final AuthorizedPlacedPreviewService previews;
    private final EvtTenantResourceGuard resourceGuard;
    private final kz.rm.iam.EvtPreviewAdmission recipientAdmission;
    private record Recipient(UUID intent,UUID user,Long membershipVersion,Long accountVersion) {}
    EvtSimulationService(JdbcTemplate jdbc,TenantAuthorization authorization,AuthorizedPlacedPreviewService previews,
                         EvtTenantResourceGuard resourceGuard,kz.rm.iam.EvtPreviewAdmission recipientAdmission){
        this.jdbc=jdbc;this.authorization=authorization;this.previews=previews;this.resourceGuard=resourceGuard;this.recipientAdmission=recipientAdmission;
    }

    public Optional<UUID> enqueue(VerifiedActor actor,UUID tenant,UUID rule,long revision,UUID event,UUID recipient){
        if(actor==null)throw new SecurityException("EVT_SIMULATION_DENIED");
        // Preliminary grant check only; don't take workspace lock before preview's account locks.
        authorization.require(actor.userId(),tenant,DomainPermission.EVT_SIMULATE);
        var preview=previews.previewStoredInTransaction(actor,tenant,rule,revision,event,recipient);
        admit(actor,tenant);
        if(preview.isEmpty())return Optional.empty();
        var limits=resourceGuard.lock(tenant);
        UUID existing=jdbc.query("""
            SELECT id FROM crm.evt_delivery_intent WHERE tenant_id=? AND rule_id=? AND revision=?
              AND recipient_id=? AND source_id=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,rule,revision,recipient,event);
        if(existing!=null)return Optional.of(existing);
        if(resourceGuard.outstanding(tenant)>=limits.maxOutstanding())
            throw new IllegalStateException("EVT_OUTSTANDING_BUDGET_EXHAUSTED");
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.evt_delivery_intent(tenant_id,id,rule_id,revision,recipient_id,source_id)
            VALUES(?,?,?,?,?,?) ON CONFLICT(tenant_id,rule_id,revision,recipient_id,source_id) DO NOTHING
            """,tenant,id,rule,revision,recipient,event);
        return Optional.of(jdbc.queryForObject("""
            SELECT id FROM crm.evt_delivery_intent WHERE tenant_id=? AND rule_id=? AND revision=?
              AND recipient_id=? AND source_id=?
            """,UUID.class,tenant,rule,revision,recipient,event));
    }

    public Optional<Claim> claim(VerifiedActor actor,UUID tenant){
        preliminary(actor,tenant);
        Recipient hint=jdbc.query("""
            SELECT id,recipient_id,recipient_membership_version,recipient_account_version
            FROM crm.evt_delivery_intent
            WHERE tenant_id=? AND ((state='PENDING' AND next_attempt_at<=clock_timestamp())
                OR (state='LEASED' AND leased_until<=clock_timestamp()))
            ORDER BY CASE WHEN state='LEASED' THEN leased_until ELSE next_attempt_at END,id LIMIT 1
            """,rs->rs.next()?recipient(rs):null,tenant);
        if(hint==null){admit(actor,tenant);return Optional.empty();}
        boolean eligible=recipientAdmission.simulationRecipientCurrent(actor,tenant,hint.user(),hint.membershipVersion(),hint.accountVersion());
        UUID operator=actor.userId();
        var limits=resourceGuard.lock(tenant);
        if(resourceGuard.liveLeases(tenant)>=limits.maxLiveLeases())return Optional.empty();
        Row row=jdbc.query("""
            SELECT id,attempt_count,state FROM crm.evt_delivery_intent
            WHERE tenant_id=? AND id=? AND ((state='PENDING' AND next_attempt_at<=clock_timestamp())
                OR (state='LEASED' AND leased_until<=clock_timestamp()))
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """,rs->rs.next()?new Row(rs.getObject(1,UUID.class),rs.getInt(2),State.valueOf(rs.getString(3))):null,tenant,hint.intent());
        if(row==null)return Optional.empty();
        if(!eligible){retire(tenant,row);return Optional.empty();}
        if(row.state()==State.LEASED){
            requireOne(jdbc.update("""
                UPDATE crm.evt_delivery_attempt SET result='EXPIRED',finished_at=clock_timestamp()
                WHERE tenant_id=? AND intent_id=? AND attempt_no=? AND result='CLAIMED'
                """,tenant,row.id(),row.attempt()));
            if(row.attempt()>=EvtSimulationRetryPolicy.MAX_ATTEMPTS){
                requireOne(jdbc.update("""
                    UPDATE crm.evt_delivery_intent SET state='DEAD',lease_token=NULL,lease_actor=NULL,leased_until=NULL
                    WHERE tenant_id=? AND id=?
                    """,tenant,row.id()));
                return Optional.empty();
            }
        }
        UUID token=UUID.randomUUID();
        int attempt=row.attempt()+1;
        requireOne(jdbc.update("""
            UPDATE crm.evt_delivery_intent SET state='LEASED',attempt_count=?,lease_token=?,lease_actor=?,
                leased_until=clock_timestamp()+interval '60 seconds'
            WHERE tenant_id=? AND id=?
            """,attempt,token,operator,tenant,row.id()));
        requireOne(jdbc.update("""
            INSERT INTO crm.evt_delivery_attempt(tenant_id,intent_id,attempt_no,lease_token,actor_id)
            VALUES(?,?,?,?,?)
            """,tenant,row.id(),attempt,token,operator));
        actor.userId();
        return Optional.of(new Claim(tenant,row.id(),token,attempt));
    }

    /** Fenced completion. UNKNOWN is terminal; never blindly replay uncertain outcomes. */
    public boolean complete(VerifiedActor actor,UUID tenant,Claim claim,Result result){
        preliminary(actor,tenant);
        if(claim==null || result==null || !tenant.equals(claim.tenant()) ||
                claim.attempt()<1 || claim.attempt()>EvtSimulationRetryPolicy.MAX_ATTEMPTS)
            throw new SecurityException("EVT_SIMULATION_DENIED");
        Recipient hint=jdbc.query("""
            SELECT id,recipient_id,recipient_membership_version,recipient_account_version
            FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
            """,rs->rs.next()?recipient(rs):null,tenant,claim.intent());
        if(hint==null){admit(actor,tenant);return false;}
        boolean eligible=recipientAdmission.simulationRecipientCurrent(actor,tenant,hint.user(),hint.membershipVersion(),hint.accountVersion());
        UUID operator=actor.userId();
        if(!eligible){
            Row leased=jdbc.query("""
                SELECT id,attempt_count,state FROM crm.evt_delivery_intent
                WHERE tenant_id=? AND id=? AND state='LEASED' AND lease_token=? AND lease_actor=?
                  AND attempt_count=? AND leased_until>clock_timestamp() FOR UPDATE
                """,rs->rs.next()?new Row(rs.getObject(1,UUID.class),rs.getInt(2),State.valueOf(rs.getString(3))):null,
                tenant,claim.intent(),claim.token(),operator,claim.attempt());
            if(leased!=null)retire(tenant,leased);
            return false;
        }
        boolean retry=result==Result.RETRYABLE && claim.attempt()<EvtSimulationRetryPolicy.MAX_ATTEMPTS;
        State next=switch(result){
            case ACCEPTED -> State.SIMULATED;
            case UNKNOWN -> State.UNKNOWN;
            case PERMANENT -> State.DEAD;
            case RETRYABLE -> retry?State.PENDING:State.DEAD;
        };
        long delay=retry?EvtSimulationRetryPolicy.delay(claim.attempt()).toSeconds():0;
        int changed=jdbc.update("""
            UPDATE crm.evt_delivery_intent SET state=?,next_attempt_at=clock_timestamp()+ (? * interval '1 second'),
                lease_token=NULL,lease_actor=NULL,leased_until=NULL
            WHERE tenant_id=? AND id=? AND state='LEASED' AND lease_token=? AND lease_actor=?
                AND attempt_count=? AND leased_until>clock_timestamp()
            """,next.name(),delay,tenant,claim.intent(),claim.token(),operator,claim.attempt());
        if(changed==0)return false;
        requireOne(jdbc.update("""
            UPDATE crm.evt_delivery_attempt SET result=?,finished_at=clock_timestamp()
            WHERE tenant_id=? AND intent_id=? AND attempt_no=? AND lease_token=? AND result='CLAIMED'
            """,result.name(),tenant,claim.intent(),claim.attempt(),claim.token()));
        actor.userId();
        return true;
    }

    private static Recipient recipient(java.sql.ResultSet rs)throws java.sql.SQLException{
        return new Recipient(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
            rs.getObject(3,Long.class),rs.getObject(4,Long.class));
    }
    private void retire(UUID tenant,Row row){
        if(row.state()==State.LEASED)requireOne(jdbc.update("""
            UPDATE crm.evt_delivery_attempt SET result='PERMANENT',finished_at=clock_timestamp()
            WHERE tenant_id=? AND intent_id=? AND attempt_no=? AND result='CLAIMED'
            """,tenant,row.id(),row.attempt()));
        requireOne(jdbc.update("""
            UPDATE crm.evt_delivery_intent SET state='DEAD',lease_token=NULL,lease_actor=NULL,leased_until=NULL
            WHERE tenant_id=? AND id=?
            """,tenant,row.id()));
    }
    private void preliminary(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null)throw new SecurityException("EVT_SIMULATION_DENIED");
        authorization.require(actor.userId(),tenant,DomainPermission.EVT_SIMULATE);
    }
    private UUID admit(VerifiedActor actor,UUID tenant){
        if(actor==null || tenant==null)throw new SecurityException("EVT_SIMULATION_DENIED");
        UUID operator=actor.userId();
        authorization.requireForCommand(operator,tenant,DomainPermission.EVT_SIMULATE);
        actor.userId();
        return operator;
    }
    private static void requireOne(int rows){
        if(rows!=1)throw new IllegalStateException("EVT_SIMULATION_INVARIANT");
    }
}

package kz.rm.evt;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;
import java.util.UUID;

/** Manual qualification only: current DRAFT, pinned revision, fresh IAM and
 * owner source validation, atomic inbox insertion. No external gateway or scheduler.
 * Never invoke from the canonical handler (account-first IAM lock ordering).
 */
@Service
@ConditionalOnProperty(name="rm.evt.inapp-qualification.enabled",havingValue="true")
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
class EventMaterializer {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final AuthorizedPlacedPreviewService previews;
    private final EventPolicyRepository policies;
    EventMaterializer(JdbcTemplate jdbc,TenantAuthorization authorization,
                      AuthorizedPlacedPreviewService previews,EventPolicyRepository policies){
        this.jdbc=jdbc;this.authorization=authorization;this.previews=previews;this.policies=policies;
    }
    public Optional<UUID> materialize(VerifiedActor actor,UUID tenant,UUID rule,long revision,
                                      UUID event,UUID recipient){
        if(actor==null || tenant==null || rule==null || event==null || recipient==null || revision<1)
            throw new SecurityException("EVT_INAPP_DENIED");
        authorization.require(actor.userId(),tenant,DomainPermission.EVT_INAPP_QUALIFY);
        // Existing secure preview acquires both accounts before workspace and policy.
        var rendered=previews.previewStoredInTransaction(actor,tenant,rule,revision,event,recipient);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.EVT_INAPP_QUALIFY);
        authorization.requireForCommand(recipient,tenant,DomainPermission.EVT_INBOX_READ);
        var head=policies.lock(tenant,rule,false);
        if(head.state()!=EventPolicyService.State.DRAFT || head.revision()!=revision)
            throw new SecurityException("EVT_INAPP_CURRENT_DRAFT_REQUIRED");
        boolean discovered=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM crm.evt_event_candidate c
                JOIN crm.int_fact_consumer_receipt r ON
                    (r.tenant_id,r.consumer_code,r.owner_module,r.source_kind,r.source_id)=
                    (c.tenant_id,c.consumer_code,c.owner_module,c.source_kind,c.source_id)
                WHERE c.tenant_id=? AND c.source_id=? AND r.disposition='APPLIED')
            """,Boolean.class,tenant,event));
        if(!discovered)throw new SecurityException("EVT_INAPP_SOURCE_NOT_DISCOVERED");
        if(rendered.isEmpty())return Optional.empty();
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.evt_notification(tenant_id,id,rule_id,revision,recipient_id,source_id,plain_text,created_by)
            VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(tenant_id,rule_id,revision,recipient_id,source_id) DO NOTHING
            """,tenant,id,rule,revision,recipient,event,rendered.orElseThrow().plainText(),actor.userId());
        actor.userId();
        return Optional.of(jdbc.queryForObject("""
            SELECT id FROM crm.evt_notification
            WHERE tenant_id=? AND rule_id=? AND revision=? AND recipient_id=? AND source_id=?
            """,UUID.class,tenant,rule,revision,recipient,event));
    }
}

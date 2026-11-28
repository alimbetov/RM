package kz.rm.evt;

import kz.rm.iam.EvtPreviewAdmission;
import kz.rm.iam.VerifiedActor;
import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.sales.SalesPlacedEventReadPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;
import java.util.UUID;
import static kz.rm.evt.PlacedNotificationRule.Access.ALLOWED;

/** Internal draft preview only. No HTTP or actual delivery.
 * A fresh transaction is needed for current IAM checks after lock waits;
 * callers must not hold owner locks or have uncommitted source changes.
 */
@Service
class AuthorizedPlacedPreviewService {
    private final EvtPreviewAdmission admission;
    private final SalesPlacedEventReadPort sales;
    private final EventPolicyRepository policies;
    private final EvtProjectionRegistry projections;
    AuthorizedPlacedPreviewService(EvtPreviewAdmission admission, SalesPlacedEventReadPort sales, EventPolicyRepository policies,EvtProjectionRegistry projections) {
        this.admission = admission;
        this.sales = sales;
        this.policies = policies;
        this.projections=projections;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<PlacedNotificationPolicy.DraftPreview> preview(
            VerifiedActor actor, UUID tenant, PlacedNotificationPolicy policy, UUID eventId, UUID recipient) {
        if (actor == null || tenant == null || policy == null || eventId == null || recipient == null
                || !tenant.equals(policy.tenantId()) || !policy.includesRecipient(recipient))
            throw new SecurityException("EVT_PREVIEW_DENIED");
        var permit = admission.require(actor, tenant, recipient);
        return render(tenant,policy,eventId,recipient,permit);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<PlacedNotificationPolicy.DraftPreview> previewStored(
            VerifiedActor actor, UUID tenant, UUID ruleId, long revision, UUID eventId, UUID recipient) {
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,true);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<PlacedNotificationPolicy.DraftPreview> previewStoredInTransaction(
            VerifiedActor actor, UUID tenant, UUID ruleId, long revision, UUID eventId, UUID recipient) {
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,false);
    }
    private Optional<PlacedNotificationPolicy.DraftPreview> previewBound(VerifiedActor actor,UUID tenant,UUID ruleId,long revision,UUID eventId,UUID recipient,boolean lifecycle){
        if(actor==null || tenant==null || ruleId==null || revision<1 || eventId==null || recipient==null)
            throw new SecurityException("EVT_PREVIEW_DENIED");
        var permit=admission.require(actor,tenant,recipient);
        var head=policies.lock(tenant,ruleId,false);
        if(head.state()==EventPolicyService.State.ARCHIVED || revision>head.revision())
            throw new SecurityException("EVT_PREVIEW_DENIED");
        var stored=policies.read(tenant,ruleId,revision);
        var policy=stored.policy();
        if(!lifecycle&&policy.eventKind()!=CanonicalFactKey.Kind.ORDER_PLACED)
            throw new SecurityException("EVT_DELIVERY_SOURCE_NOT_ADMITTED");
        if(!policy.includesRecipient(recipient))throw new SecurityException("EVT_PREVIEW_DENIED");
        return render(tenant,policy,eventId,recipient,permit);
    }

    private Optional<PlacedNotificationPolicy.DraftPreview> render(UUID tenant,PlacedNotificationPolicy policy,
            UUID eventId,UUID recipient,EvtPreviewAdmission.Permit permit) {
        var key=new CanonicalFactKey(tenant,CanonicalFactKey.Owner.SALES,policy.eventKind(),eventId);
        var projection=policy.eventKind()!=CanonicalFactKey.Kind.ORDER_PLACED?
            projections.requireLifecycle(permit,tenant,recipient,key,2).booked():
            policy.requiresTypedFields()?projections.requireBooked(permit,tenant,recipient,key,2):null;
        UUID order=projection==null?sales.requireOrder(permit,tenant,recipient,eventId):projection.orderId();
        var facts=projection==null?null:new TypedEventCondition.Facts(order,projection.total(),projection.currency(),projection.lineCount(),key.kind().name().substring(6));
        var occurrence = new PlacedNotificationRule.Occurrence(
                key, order,facts);
        // Evidence is built here, never accepted from an external caller.
        var evidence = new PlacedNotificationRule.Evidence(occurrence, recipient,
                ALLOWED, ALLOWED, ALLOWED, ALLOWED);
        var result = policy.preview(occurrence, evidence);
        permit.assertCurrent(tenant, recipient);
        return result;
    }
}

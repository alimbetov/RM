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
    private final kz.rm.iam.TenantAuthorization authorization;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    enum EvaluationOutcome { MATCHED, NO_MATCH, UNKNOWN }
    record EvaluationReceipt(UUID id,CanonicalFactKey key,UUID rule,long revision,UUID recipient,EvaluationOutcome outcome){}
    private record Evaluated(Optional<PlacedNotificationPolicy.DraftPreview> preview,TypedEventCondition.Truth truth){}
    AuthorizedPlacedPreviewService(EvtPreviewAdmission admission, SalesPlacedEventReadPort sales, EventPolicyRepository policies,EvtProjectionRegistry projections,kz.rm.iam.TenantAuthorization authorization,org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.admission = admission;
        this.sales = sales;
        this.policies = policies;
        this.projections=projections;this.authorization=authorization;this.jdbc=jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<PlacedNotificationPolicy.DraftPreview> preview(
            VerifiedActor actor, UUID tenant, PlacedNotificationPolicy policy, UUID eventId, UUID recipient) {
        if (actor == null || tenant == null || policy == null || eventId == null || recipient == null
                || !tenant.equals(policy.tenantId()) || !policy.includesRecipient(recipient))
            throw new SecurityException("EVT_PREVIEW_DENIED");
        if(EventFieldCatalog.inventory(policy.eventKind()))return renderInventory(tenant,policy,eventId,recipient,admission.requireInventory(actor,tenant,recipient)).preview();
        var permit = admission.require(actor, tenant, recipient);
        return render(tenant,policy,eventId,recipient,permit).preview();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<PlacedNotificationPolicy.DraftPreview> previewStored(
            VerifiedActor actor, UUID tenant, UUID ruleId, long revision, UUID eventId, UUID recipient) {
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,true,false).preview();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<PlacedNotificationPolicy.DraftPreview> previewStoredInTransaction(
            VerifiedActor actor, UUID tenant, UUID ruleId, long revision, UUID eventId, UUID recipient) {
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,false,false).preview();
    }
    /** Native draft preview joins the admitted transaction; distinct from PLACED-only delivery. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Optional<PlacedNotificationPolicy.DraftPreview> nativePreviewStored(
            VerifiedActor actor, UUID tenant, UUID ruleId, long revision, UUID eventId, UUID recipient) {
        if(actor==null||!actor.isNativeSession())throw new SecurityException("EVT_NATIVE_SESSION_REQUIRED");
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,true,false).preview();
    }
    private record Bound(Optional<PlacedNotificationPolicy.DraftPreview> preview,EvaluationReceipt receipt){}
    /** Explicit qualification evaluation of one pinned revision and recipient.
     * No discovery cursor, action intent, notification or automatic replay.
     */
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public EvaluationReceipt evaluateStored(VerifiedActor actor,UUID tenant,UUID ruleId,long revision,UUID eventId,UUID recipient){
        return previewBound(actor,tenant,ruleId,revision,eventId,recipient,true,true).receipt();
    }
    private Bound previewBound(VerifiedActor actor,UUID tenant,UUID ruleId,long revision,UUID eventId,UUID recipient,boolean lifecycle,boolean persist){
        if(actor==null || tenant==null || ruleId==null || revision<1 || eventId==null || recipient==null)
            throw new SecurityException("EVT_PREVIEW_DENIED");
        authorization.require(actor.userId(),tenant,kz.rm.iam.DomainPermission.EVT_PREVIEW);
        var binding=policies.binding(tenant,ruleId,revision);
        if(!lifecycle&&binding!=CanonicalFactKey.Kind.ORDER_PLACED)throw new SecurityException("EVT_DELIVERY_SOURCE_NOT_ADMITTED");
        boolean inventory=EventFieldCatalog.inventory(binding);
        var inventoryPermit=inventory?admission.requireInventory(actor,tenant,recipient):null;
        var permit=inventory?null:admission.require(actor,tenant,recipient);
        var head=policies.lock(tenant,ruleId,false);
        if(head.state()==EventPolicyService.State.ARCHIVED || revision>head.revision())
            throw new SecurityException("EVT_PREVIEW_DENIED");
        var stored=policies.read(tenant,ruleId,revision);
        var policy=stored.policy();
        if(!lifecycle&&policy.eventKind()!=CanonicalFactKey.Kind.ORDER_PLACED)
            throw new SecurityException("EVT_DELIVERY_SOURCE_NOT_ADMITTED");
        if(!policy.includesRecipient(recipient))throw new SecurityException("EVT_PREVIEW_DENIED");
        if(policy.eventKind()!=binding)throw new SecurityException("EVT_PREVIEW_DENIED");
        if(!persist){
            var evaluated=inventory?renderInventory(tenant,policy,eventId,recipient,inventoryPermit):render(tenant,policy,eventId,recipient,permit);
            return new Bound(evaluated.preview(),null);
        }
        var key=new CanonicalFactKey(tenant,inventory?CanonicalFactKey.Owner.INVENTORY:CanonicalFactKey.Owner.SALES,binding,eventId);
        kz.rm.intelligence.CanonicalFactDeliveryService.Envelope envelope;
        PlacedNotificationRule.Occurrence occurrence;
        if(inventory){
            var verified=projections.requireVerifiedInventory(inventoryPermit,tenant,recipient,key,2);
            var p=verified.facts();
            envelope=verified.envelope();
            occurrence=new PlacedNotificationRule.Occurrence(key,null,null,
                new TypedEventCondition.MovementFacts(p.warehouse(),p.item(),p.direction(),p.postingVersion()));
        }else{
            var verified=sales.requireVerifiedLifecycle(permit,tenant,recipient,key);
            var p=verified.facts().booked();
            envelope=verified.envelope();
            occurrence=new PlacedNotificationRule.Occurrence(key,p.orderId(),
                new TypedEventCondition.Facts(p.orderId(),p.total(),p.currency(),p.lineCount(),key.kind().name().substring(6)));
        }
        var outcome=switch(policy.conditionTruth(occurrence)){
            case TRUE -> EvaluationOutcome.MATCHED;
            case FALSE -> EvaluationOutcome.NO_MATCH;
            case UNKNOWN -> EvaluationOutcome.UNKNOWN;
        };
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.evt_evaluation_receipt(tenant_id,id,owner_module,source_kind,source_id,rule_id,revision,recipient_id,source_digest,source_schema_version,outcome,evaluated_by)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(tenant_id,owner_module,source_kind,source_id,rule_id,revision,recipient_id) DO NOTHING
            """,tenant,id,key.owner().name(),key.kind().name(),eventId,ruleId,revision,recipient,envelope.digest(),envelope.schemaVersion(),outcome.name(),actor.userId());
        var receipt=jdbc.queryForObject("""
            SELECT id,outcome,source_digest,source_schema_version FROM crm.evt_evaluation_receipt
            WHERE tenant_id=? AND owner_module=? AND source_kind=? AND source_id=? AND rule_id=? AND revision=? AND recipient_id=?
            """,(rs,n)->{
                if(!envelope.digest().equals(rs.getString(3))||envelope.schemaVersion()!=rs.getInt(4)||!outcome.name().equals(rs.getString(2)))
                    throw new IllegalStateException("EVT_EVALUATION_CONFLICT");
                return new EvaluationReceipt(rs.getObject(1,UUID.class),key,ruleId,revision,recipient,EvaluationOutcome.valueOf(rs.getString(2)));
            },tenant,key.owner().name(),key.kind().name(),eventId,ruleId,revision,recipient);
        if(inventory)inventoryPermit.assertCurrent(tenant,recipient);else permit.assertCurrent(tenant,recipient);
        return new Bound(Optional.empty(),receipt);
    }

    private Evaluated renderInventory(UUID tenant,PlacedNotificationPolicy policy,UUID eventId,UUID recipient,EvtPreviewAdmission.InventoryPermit permit){
        var key=new CanonicalFactKey(tenant,CanonicalFactKey.Owner.INVENTORY,policy.eventKind(),eventId);
        var p=projections.requireInventory(permit,tenant,recipient,key,2);
        var facts=new TypedEventCondition.MovementFacts(p.warehouse(),p.item(),p.direction(),p.postingVersion());
        var occurrence=new PlacedNotificationRule.Occurrence(key,null,null,facts);
        var result=policy.preview(occurrence,new PlacedNotificationRule.Evidence(occurrence,recipient,ALLOWED,ALLOWED,ALLOWED,ALLOWED));
        permit.assertCurrent(tenant,recipient);
        return new Evaluated(result,policy.conditionTruth(occurrence));
    }

    private Evaluated render(UUID tenant,PlacedNotificationPolicy policy,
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
        return new Evaluated(result,policy.conditionTruth(occurrence));
    }
}

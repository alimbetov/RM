package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import static kz.rm.evt.EventPolicyRepository.Head;

/** PostgreSQL draft management; adapted from Collectra expected-version and
 * pinned template binding contracts. ACTIVE and delivery deliberately absent.
 * Entry points own their transaction; do not call while holding owner locks.
 */
@Service
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
public class EventPolicyService {
    public enum State { DRAFT, PAUSED, ARCHIVED }
    public record DraftInput(UUID exactOrderId,String body,Set<UUID> recipients,String conditionExpression,CanonicalFactKey.Kind eventKind) {
        public DraftInput(UUID exactOrderId,String body,Set<UUID> recipients,String conditionExpression){this(exactOrderId,body,recipients,conditionExpression,CanonicalFactKey.Kind.ORDER_PLACED);}
        public DraftInput(UUID exactOrderId,String body,Set<UUID> recipients){this(exactOrderId,body,recipients,null);}
        public DraftInput {
            if(eventKind==null||(EventFieldCatalog.inventory(eventKind)&&conditionExpression==null))
                throw new IllegalArgumentException("EVT_RULE_SOURCE_NOT_ADMITTED");
            if(conditionExpression!=null){
                if(exactOrderId!=null)throw new IllegalArgumentException("EVT_CONDITION_CONFLICT");
                TypedEventCondition.compile(conditionExpression,eventKind);
            }
            Objects.requireNonNull(recipients);
            if(recipients.isEmpty() || recipients.size()>PlacedNotificationRule.MAX_RECIPIENTS)
                throw new IllegalArgumentException("EVT_DRAFT_LIMIT");
            recipients=Set.copyOf(recipients);
            // Validate the exact existing RM grammar before any SQL write.
            PlacedNotificationTemplate.compile(new UUID(0,0),1,body,EventFieldCatalog.inventory(eventKind));
        }
    }
    public record Snapshot(UUID ruleId,long currentRevision,long rowVersion,State state,
                           long selectedRevision,DraftInput draft) {}
    public record PolicySummary(UUID ruleId,long currentRevision,long rowVersion,State state) {}
    public record PolicyEvent(long rowVersion,long revision,UUID actorId,String actionCode,State state) {}
    public record PolicyPage(List<PolicySummary> items,UUID nextAfterRuleId) {}
    public record HistoryPage(List<PolicyEvent> items,Long nextAfterVersion) {}
    private final TenantAuthorization authorization;
    private final EventPolicyRepository repository;
    EventPolicyService(TenantAuthorization authorization,EventPolicyRepository repository){
        this.authorization=authorization;this.repository=repository;
    }

    public Snapshot create(VerifiedActor actor,UUID tenant,DraftInput draft){
        Objects.requireNonNull(draft);
        authorization.requireEvtPolicyManage(actor,tenant,draft.recipients());
        validateNewCurrencyLiterals(draft);
        UUID rule=UUID.randomUUID();
        repository.append(tenant,rule,1,draft);
        repository.create(tenant,rule);
        var head=new Head(1,0,State.DRAFT);
        repository.evidence(tenant,rule,head,actor.userId(),"CREATED");
        return snapshot(tenant,rule,head,1);
    }

    public Snapshot revise(VerifiedActor actor,UUID tenant,UUID rule,long expectedVersion,DraftInput draft){
        Objects.requireNonNull(draft);
        authorization.requireEvtPolicyManage(actor,tenant,draft.recipients());
        validateNewCurrencyLiterals(draft);
        var before=repository.lock(tenant,rule,true);
        requireVersion(before,expectedVersion);
        if(before.state()!=State.DRAFT)throw new IllegalStateException("EVT_DRAFT_REQUIRED");
        var after=new Head(Math.addExact(before.revision(),1),Math.addExact(before.version(),1),State.DRAFT);
        repository.append(tenant,rule,after.revision(),draft);
        repository.advance(tenant,rule,before,after);
        repository.evidence(tenant,rule,after,actor.userId(),"REVISED");
        return snapshot(tenant,rule,after,after.revision());
    }

    public Snapshot transition(VerifiedActor actor,UUID tenant,UUID rule,long expectedVersion,State target){
        authorization.requireEvtPolicyManage(actor,tenant,Set.of());
        var before=repository.lock(tenant,rule,true);
        requireVersion(before,expectedVersion);
        if(target==null || before.state()==State.ARCHIVED || before.state()==target)
            throw new IllegalStateException("EVT_RULE_TRANSITION");
        var after=new Head(before.revision(),Math.addExact(before.version(),1),target);
        repository.advance(tenant,rule,before,after);
        repository.evidence(tenant,rule,after,actor.userId(),switch(target){
            case PAUSED->"PAUSED";case DRAFT->"REOPENED";case ARCHIVED->"ARCHIVED";
        });
        return snapshot(tenant,rule,after,after.revision());
    }

    public Snapshot get(VerifiedActor actor,UUID tenant,UUID rule,long revision){
        authorization.requireEvtPolicyManage(actor,tenant,Set.of());
        var head=repository.lock(tenant,rule,false);
        if(revision<1 || revision>head.revision())throw new SecurityException("EVT_REVISION_NOT_FOUND");
        return snapshot(tenant,rule,head,revision);
    }

    /** Management discovery exposes metadata only, never template or audience contents. */
    public PolicyPage list(VerifiedActor actor,UUID tenant,UUID afterRuleId,int limit){
        requirePageLimit(limit);
        authorization.requireEvtPolicyManage(actor,tenant,Set.of());
        var rows=repository.list(tenant,afterRuleId,limit+1);
        var items=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        return new PolicyPage(items,rows.size()>limit?items.getLast().ruleId():null);
    }

    /** Version -1 starts at CREATED (version 0). */
    public HistoryPage history(VerifiedActor actor,UUID tenant,UUID rule,long afterVersion,int limit){
        requirePageLimit(limit);
        if(afterVersion< -1)throw new IllegalArgumentException("EVT_HISTORY_CURSOR");
        authorization.requireEvtPolicyManage(actor,tenant,Set.of());
        repository.lock(tenant,rule,false);
        var rows=repository.history(tenant,rule,afterVersion,limit+1);
        var items=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        return new HistoryPage(items,rows.size()>limit?items.getLast().rowVersion():null);
    }

    private static void requirePageLimit(int limit){
        if(limit<1||limit>100)throw new IllegalArgumentException("EVT_PAGE_LIMIT");
    }

    private Snapshot snapshot(UUID tenant,UUID rule,Head head,long revision){
        return new Snapshot(rule,head.revision(),head.version(),head.state(),revision,
            repository.read(tenant,rule,revision).input());
    }
    private static void validateNewCurrencyLiterals(DraftInput draft){
        if(draft.conditionExpression()!=null)
            TypedEventCondition.compile(draft.conditionExpression(),draft.eventKind()).currencyLiterals()
                .forEach(kz.rm.organization.TenantCurrencyPolicyService::requireKnownCurrency);
    }
    private static void requireVersion(Head head,long expected){
        if(head.version()!=expected)throw new IllegalStateException("EVT_VERSION_CONFLICT");
    }
}

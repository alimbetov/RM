package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import java.util.*;

/** IE-06 draft-only pure evaluator. Not an IAM permit or delivery admission.
 * Only trusted owner/IAM adapters may construct evidence; no adapter is wired.
 * Evidence must be re-read in the authorized transaction at eventual dispatch.
 */
final class PlacedNotificationRule {
    static final int MAX_RECIPIENTS = 100;
    enum Access { ALLOWED, DENIED, UNKNOWN }
    enum Outcome { CANDIDATE, RULE_MISMATCH, EVIDENCE_MISSING, INELIGIBLE }
    sealed interface Condition permits AllPlaced, ExactOrder, Typed {
        boolean matches(Occurrence occurrence);
    }
    record AllPlaced() implements Condition {
        public boolean matches(Occurrence occurrence) { return true; }
    }
    record ExactOrder(UUID id) implements Condition {
        ExactOrder { Objects.requireNonNull(id); }
        public boolean matches(Occurrence occurrence) { return id.equals(occurrence.orderId()); }
    }
    record Typed(TypedEventCondition compiled) implements Condition {
        Typed { Objects.requireNonNull(compiled); }
        public boolean matches(Occurrence occurrence){return compiled.evaluate(occurrence.key().owner()==CanonicalFactKey.Owner.INVENTORY?occurrence.movement():occurrence.facts())==TypedEventCondition.Truth.TRUE;}
    }
    record Occurrence(CanonicalFactKey key, UUID orderId,TypedEventCondition.Facts facts,TypedEventCondition.MovementFacts movement) {
        Occurrence(CanonicalFactKey key,UUID orderId,TypedEventCondition.Facts facts){this(key,orderId,facts,null);}
        Occurrence(CanonicalFactKey key,UUID orderId){this(key,orderId,null);}
        Occurrence {
            Objects.requireNonNull(key);
            if(key.owner()==CanonicalFactKey.Owner.INVENTORY){
                if(orderId!=null||facts!=null||movement==null)throw new IllegalArgumentException("EVT_MOVEMENT_FACT_REQUIRED");
            }else {
            Objects.requireNonNull(orderId);
            if(facts!=null&&!orderId.equals(facts.orderId()))throw new IllegalArgumentException("EVT_FACT_ORDER_MISMATCH");
            if (key.owner() != CanonicalFactKey.Owner.SALES || key.kind()==CanonicalFactKey.Kind.STOCK_MOVEMENT)
                throw new IllegalArgumentException("EVT_SALES_REQUIRED");
            if(facts!=null&&!facts.status().equals(key.kind().name().substring(6)))throw new IllegalArgumentException("EVT_FACT_STATUS_MISMATCH");
            if(movement!=null)throw new IllegalArgumentException("EVT_MOVEMENT_FACT_DENIED");
            }
        }
    }
    record Evidence(Occurrence occurrence, UUID userId, Access activeHuman,
                    Access activeMembership, Access salesRead, Access sourceVisibility) {
        Evidence {
            Objects.requireNonNull(occurrence); Objects.requireNonNull(userId);
            Objects.requireNonNull(activeHuman); Objects.requireNonNull(activeMembership);
            Objects.requireNonNull(salesRead); Objects.requireNonNull(sourceVisibility);
        }
        boolean eligible() {
            return activeHuman == Access.ALLOWED && activeMembership == Access.ALLOWED
                    && salesRead == Access.ALLOWED && sourceVisibility == Access.ALLOWED;
        }
    }
    record Result(UUID userId, Outcome outcome) {}
    record Draft(UUID tenantId, UUID ruleId, long revision, Condition condition,
                 Set<UUID> audience,CanonicalFactKey.Kind eventKind) {
        Draft(UUID tenantId,UUID ruleId,long revision,Condition condition,Set<UUID> audience){
            this(tenantId,ruleId,revision,condition,audience,CanonicalFactKey.Kind.ORDER_PLACED);
        }
        Draft {
            if(eventKind==null||(eventKind==CanonicalFactKey.Kind.STOCK_MOVEMENT&&!(condition instanceof Typed)))throw new IllegalArgumentException("EVT_RULE_SOURCE_NOT_ADMITTED");
            Objects.requireNonNull(tenantId); Objects.requireNonNull(ruleId);
            Objects.requireNonNull(condition); Objects.requireNonNull(audience);
            if (revision < 1 || audience.isEmpty() || audience.size() > MAX_RECIPIENTS)
                throw new IllegalArgumentException("EVT_DRAFT_LIMIT");
            audience = Set.copyOf(audience);
        }
        TypedEventCondition.Truth conditionTruth(Occurrence occurrence){
            if(!tenantId.equals(occurrence.key().tenantId()))throw new SecurityException("EVT_SCOPE_DENIED");
            if(eventKind!=occurrence.key().kind())return TypedEventCondition.Truth.FALSE;
            if(condition instanceof Typed typed)return typed.compiled().evaluate(
                occurrence.key().owner()==CanonicalFactKey.Owner.INVENTORY?occurrence.movement():occurrence.facts());
            return condition.matches(occurrence)?TypedEventCondition.Truth.TRUE:TypedEventCondition.Truth.FALSE;
        }
        List<Result> evaluate(Occurrence occurrence, List<Evidence> evidence) {
            Objects.requireNonNull(occurrence); Objects.requireNonNull(evidence);
            if (!tenantId.equals(occurrence.key().tenantId()))
                throw new SecurityException("EVT_SCOPE_DENIED");
            if (evidence.size() > MAX_RECIPIENTS)
                throw new IllegalArgumentException("EVT_EVIDENCE_LIMIT");
            Map<UUID, Evidence> byUser = new HashMap<>();
            for (Evidence entry : evidence) {
                Objects.requireNonNull(entry);
                if (!occurrence.equals(entry.occurrence()) || !audience.contains(entry.userId()))
                    throw new SecurityException("EVT_SCOPE_DENIED");
                if (byUser.putIfAbsent(entry.userId(), entry) != null)
                    throw new IllegalArgumentException("EVT_DUPLICATE_EVIDENCE");
            }
            boolean matches = conditionTruth(occurrence)==TypedEventCondition.Truth.TRUE;
            return audience.stream().sorted().map(user -> {
                Evidence entry = byUser.get(user);
                Outcome outcome = !matches ? Outcome.RULE_MISMATCH : entry == null
                        ? Outcome.EVIDENCE_MISSING : entry.eligible()
                        ? Outcome.CANDIDATE : Outcome.INELIGIBLE;
                return new Result(user, outcome);
            }).toList();
        }
    }
}

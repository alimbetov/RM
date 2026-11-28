package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Immutable, draft-only IE-06 policy. No activation, persistence or delivery.
 * Internal preview accepts synthetic or trusted evidence, not a client payload.
 * Neither evidence nor preview proves authorization; a future adapter must
 * independently admit the operator, source and recipient inside a transaction.
 */
final class PlacedNotificationPolicy {
    static final class TemplateRevision {
        private final UUID tenantId;
        private final PlacedNotificationTemplate compiled;

        private TemplateRevision(UUID tenantId, PlacedNotificationTemplate compiled) {
            this.tenantId = Objects.requireNonNull(tenantId);
            this.compiled = Objects.requireNonNull(compiled);
        }

        static TemplateRevision compile(UUID tenantId, UUID templateId, long revision, String body) {
            return compile(tenantId,templateId,revision,body,false);
        }
        static TemplateRevision compile(UUID tenantId,UUID templateId,long revision,String body,boolean inventory){
            return new TemplateRevision(tenantId,
                    PlacedNotificationTemplate.compile(templateId, revision, body,inventory));
        }
    }

    record DraftPreview(CanonicalFactKey eventKey, UUID orderId, UUID ruleId, long ruleRevision,
                        UUID recipientId, UUID templateId, long templateRevision, String plainText) {}

    private final PlacedNotificationRule.Draft rule;
    private final TemplateRevision template;

    PlacedNotificationPolicy(PlacedNotificationRule.Draft rule, TemplateRevision template) {
        this.rule = Objects.requireNonNull(rule);
        this.template = Objects.requireNonNull(template);
        if (!rule.tenantId().equals(template.tenantId))
            throw new SecurityException("EVT_SCOPE_DENIED");
    }

    CanonicalFactKey.Kind eventKind(){return rule.eventKind();}
    boolean requiresTypedFields(){return rule.condition() instanceof PlacedNotificationRule.Typed;}
    UUID tenantId() { return rule.tenantId(); }
    boolean includesRecipient(UUID userId) { return rule.audience().contains(userId); }

    TypedEventCondition.Truth conditionTruth(PlacedNotificationRule.Occurrence occurrence){return rule.conditionTruth(occurrence);}

    Optional<DraftPreview> preview(PlacedNotificationRule.Occurrence occurrence,
                                   PlacedNotificationRule.Evidence evidence) {
        Objects.requireNonNull(occurrence);
        if (!rule.tenantId().equals(occurrence.key().tenantId()))
            throw new SecurityException("EVT_SCOPE_DENIED");
        if (evidence == null) return Optional.empty();
        boolean candidate = rule.evaluate(occurrence, List.of(evidence)).stream()
                .anyMatch(result -> result.userId().equals(evidence.userId())
                        && result.outcome() == PlacedNotificationRule.Outcome.CANDIDATE);
        if (!candidate) return Optional.empty();
        var rendered = occurrence.movement()!=null?template.compiled.previewMovement(occurrence.movement()):template.compiled.preview(occurrence.orderId(),occurrence.key().kind().name().substring(6));
        return Optional.of(new DraftPreview(occurrence.key(), occurrence.orderId(), rule.ruleId(),
                rule.revision(), evidence.userId(), rendered.templateId(), rendered.revision(),
                rendered.plainText()));
    }
}

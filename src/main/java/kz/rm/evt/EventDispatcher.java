package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactDeliveryService;
import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Trusted internal qualification invoker. Reuses canonical receipt/rollback,
 * not a second cursor or event bus. The callback writes source identity ONLY:
 * no IAM, rule, recipient or notification locks, no external effect.
 * Historical replay creates candidates, never messages automatically.
 */
@Service
@ConditionalOnProperty(name="rm.evt.inapp-qualification.enabled",havingValue="true")
class EventDispatcher {
    static final String CONSUMER=CanonicalFactDeliveryService.EVT_DISCOVERY_CONSUMER;
    private final CanonicalFactDeliveryService canonical;
    private final JdbcTemplate jdbc;
    EventDispatcher(CanonicalFactDeliveryService canonical,JdbcTemplate jdbc){
        this.canonical=canonical;this.jdbc=jdbc;
    }
    void open(UUID tenant){canonical.openEvtQualificationConsumer(tenant);}
    Optional<CanonicalFactDeliveryService.Step> step(UUID tenant){return step(tenant,()->{});}
    // Package-private failure seam: used by qualification, not a transport input.
    Optional<CanonicalFactDeliveryService.Step> step(UUID tenant,Runnable afterInsert){
        Objects.requireNonNull(afterInsert);
        return canonical.consumeEvtQualificationNext(tenant,fact->register(jdbc,tenant,fact,afterInsert));
    }
    static CanonicalFactDeliveryService.Effect register(JdbcTemplate jdbc,UUID tenant,
            CanonicalFactDeliveryService.Envelope fact,Runnable afterInsert){
            var key=fact.key();
            if(!tenant.equals(key.tenantId()))throw new SecurityException("EVT_SOURCE_TENANT");
            if(key.owner()!=CanonicalFactKey.Owner.SALES ||
                    key.kind()!=CanonicalFactKey.Kind.ORDER_PLACED || fact.schemaVersion()!=2)
                return CanonicalFactDeliveryService.Effect.OUTSIDE_COVERAGE;
            jdbc.update("""
                INSERT INTO crm.evt_event_candidate(tenant_id,source_id) VALUES(?,?)
                ON CONFLICT(tenant_id,source_id) DO NOTHING
                """,tenant,key.sourceId());
            afterInsert.run();
            return CanonicalFactDeliveryService.Effect.APPLIED;
    }
}

package kz.rm.evt;

import kz.rm.iam.VerifiedServiceActor;
import kz.rm.intelligence.CanonicalFactDeliveryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.Optional;
import java.util.UUID;

/** Explicitly invoked discovery only. No scheduler, policy activation or inbox write. */
@Service
@ConditionalOnProperty(name="rm.evt.worker-discovery.enabled",havingValue="true")
class EvtWorkerDiscoveryService {
    private final CanonicalFactDeliveryService canonical;
    private final JdbcTemplate jdbc;
    EvtWorkerDiscoveryService(CanonicalFactDeliveryService canonical,JdbcTemplate jdbc){
        this.canonical=canonical;this.jdbc=jdbc;
    }
    void open(VerifiedServiceActor actor,UUID tenant){canonical.openEvtWorkerConsumer(tenant,actor);}
    Optional<CanonicalFactDeliveryService.Step> step(VerifiedServiceActor actor,UUID tenant){
        return canonical.consumeEvtWorkerNext(tenant,actor,
            fact->EventDispatcher.register(jdbc,tenant,fact,()->{}));
    }
}

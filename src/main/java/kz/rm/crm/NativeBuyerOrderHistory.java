package kz.rm.crm;

import kz.rm.iam.NativeSessionService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
final class NativeBuyerOrderHistory {
    private final NativeSessionService sessions;
    private final CrmBuyerLinkService links;

    NativeBuyerOrderHistory(NativeSessionService sessions, CrmBuyerLinkService links) {
        this.sessions = sessions;
        this.links = links;
    }

    List<CrmBuyerLinkService.BuyerOrder> read(String token, UUID tenant, UUID customer, UUID expectedBuyer, int limit) {
        UUID observedBuyer = sessions.withActor(token, actor -> links.confirmedBuyerForHistory(actor, tenant, customer));
        if (observedBuyer == null) {
            return List.of();
        }
        if (!observedBuyer.equals(expectedBuyer)) {
            throw new SecurityException("Buyer link changed");
        }
        // Only a tenant-authorized link supplies the account lock hint. Recheck the link under the lock.
        return sessions.withActorAndAccounts(token, Set.of(observedBuyer),
                actor -> links.orderHistoryObserved(actor, tenant, customer, observedBuyer, limit));
    }
}

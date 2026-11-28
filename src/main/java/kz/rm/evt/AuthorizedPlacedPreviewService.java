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

/** Internal draft preview only. No HTTP, policy persistence or delivery.
 * A fresh transaction is needed for current IAM checks after lock waits;
 * callers must not hold owner locks or have uncommitted source changes.
 */
@Service
class AuthorizedPlacedPreviewService {
    private final EvtPreviewAdmission admission;
    private final SalesPlacedEventReadPort sales;
    AuthorizedPlacedPreviewService(EvtPreviewAdmission admission, SalesPlacedEventReadPort sales) {
        this.admission = admission;
        this.sales = sales;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Optional<PlacedNotificationPolicy.DraftPreview> preview(
            VerifiedActor actor, UUID tenant, PlacedNotificationPolicy policy, UUID eventId, UUID recipient) {
        if (actor == null || tenant == null || policy == null || eventId == null || recipient == null
                || !tenant.equals(policy.tenantId()) || !policy.includesRecipient(recipient))
            throw new SecurityException("EVT_PREVIEW_DENIED");
        var permit = admission.require(actor, tenant, recipient);
        UUID order = sales.requireOrder(permit, tenant, recipient, eventId);
        var occurrence = new PlacedNotificationRule.Occurrence(
                new CanonicalFactKey(tenant, CanonicalFactKey.Owner.SALES,
                        CanonicalFactKey.Kind.ORDER_PLACED, eventId), order);
        // Evidence is built here, never accepted from an external caller.
        var evidence = new PlacedNotificationRule.Evidence(occurrence, recipient,
                ALLOWED, ALLOWED, ALLOWED, ALLOWED);
        var result = policy.preview(occurrence, evidence);
        permit.assertCurrent(tenant, recipient);
        return result;
    }
}

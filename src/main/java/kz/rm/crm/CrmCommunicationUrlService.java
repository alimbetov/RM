package kz.rm.crm;

import java.net.URI;
import java.util.UUID;
import kz.rm.iam.VerifiedActor;
import kz.rm.url.BusinessUrlResolver;
import kz.rm.url.PublicUrlResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Internal delivery adapter; no HTTP controller, no dispatch, no token logging.
 * Existing consent service owns issuance, authorization and persistence. */
@Service
public class CrmCommunicationUrlService {
    private final CrmEmailUnsubscribeService consent;
    private final BusinessUrlResolver links;
    private final PublicUrlResolver urls;
    private final boolean enabled;
    public CrmCommunicationUrlService(CrmEmailUnsubscribeService consent,BusinessUrlResolver links,
            PublicUrlResolver urls,@Value("${rm.security.public-communications.qualification-enabled:false}") boolean enabled) {
        this.consent=consent;this.links=links;this.urls=urls;this.enabled=enabled;
    }
    public URI issueUnsubscribe(VerifiedActor actor,UUID tenant,UUID contact,CrmEmailUnsubscribeService.Category category) {
        requireDeliveryOrigin();
        return links.unsubscribe(consent.issue(actor,tenant,contact,category));
    }
    public PreferenceLinks issuePreferences(VerifiedActor actor,UUID tenant,UUID contact) {
        requireDeliveryOrigin();
        String token=consent.issuePreferences(actor,tenant,contact);
        return new PreferenceLinks(links.preferences(token),links.unsubscribeAll(token));
    }
    private void requireDeliveryOrigin() {
        if(!enabled || !"https".equals(urls.origin().getScheme()))
            throw new IllegalStateException("Communication URL issuance unavailable");
    }
    public record PreferenceLinks(URI preferences,URI unsubscribeAll) {
        @Override public String toString(){return "PreferenceLinks[REDACTED]";}
    }
}

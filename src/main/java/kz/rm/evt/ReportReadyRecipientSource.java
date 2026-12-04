package kz.rm.evt;

import kz.rm.files.PublishedReportAccess;
import kz.rm.iam.VerifiedActor;
import kz.rm.iam.NativeSessionService;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Dormant recipient-side projection of committed REPORT_PUBLISHED.
 * No rule, delivery, ACK or canonical registry activation. Recipient is the
 * actual admitted actor, never a supplied recipient UUID. */
public final class ReportReadyRecipientSource {
    private final PublishedReportAccess access;
    public ReportReadyRecipientSource(PublishedReportAccess access){this.access=Objects.requireNonNull(access);}
    public Optional<PublishedReportAccess.ReadyEvent> find(VerifiedActor recipient,UUID tenant,UUID event){
        return access.event(recipient,tenant,event);
    }
    public Optional<PublishedReportAccess.ReadyEvent> findNative(NativeSessionService sessions,String token,UUID tenant,UUID event){
        return access.eventNative(sessions,token,tenant,event);
    }
}

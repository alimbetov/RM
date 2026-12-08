package kz.rm.iam;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Verified workload identity, never a user command credential. */
public final class VerifiedServiceActor {
    enum Purpose { INT_INTRADAY, EVT_DISCOVERY, REPORT_EXECUTION }
    private final Purpose purpose;
    private final UUID account;
    private final String subject;
    private final Instant expiry;
    VerifiedServiceActor(UUID account,String subject,Instant expiry) {
        this(account,subject,expiry,Purpose.INT_INTRADAY);
    }
    VerifiedServiceActor(UUID account,String subject,Instant expiry,Purpose purpose) {
        this.purpose=Objects.requireNonNull(purpose);
        this.account=Objects.requireNonNull(account);
        this.subject=Objects.requireNonNull(subject);
        this.expiry=Objects.requireNonNull(expiry);
        accountId();
    }
    public UUID accountId(){
        if(!Instant.now().isBefore(expiry))throw new SecurityException("INT_SERVICE_EXPIRED");
        return account;
    }
    String subject(){return subject;}
    void requirePurpose(Purpose expected){
        accountId();
        if(purpose!=expected)throw new SecurityException("SERVICE_PURPOSE_DENIED");
    }
    public Instant expiresAt(){return expiry;}
}

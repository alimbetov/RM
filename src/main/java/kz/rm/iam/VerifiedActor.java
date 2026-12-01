package kz.rm.iam;

import java.time.Instant;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Trusted request principal. Native instances are usable only inside their
 * owning session-admitted transaction. OIDC behavior is unchanged.
 */
public final class VerifiedActor {
    private final UUID userId;
    private final Instant expiresAt;
    private final TransactionSynchronization nativeAdmission;
    private boolean nativeAdmissionClosed;

    VerifiedActor(UUID userId, Instant expiresAt) {
        this(userId,expiresAt,null);
    }

    VerifiedActor(UUID userId, Instant expiresAt, TransactionSynchronization nativeAdmission) {
        if(userId==null || expiresAt==null || !Instant.now().isBefore(expiresAt))
            throw new SecurityException("Active verified principal required");
        this.userId=userId;
        this.expiresAt=expiresAt;
        this.nativeAdmission=nativeAdmission;
    }

    boolean isNative(){return nativeAdmission!=null;}
    public boolean isNativeSession(){userId();return nativeAdmission!=null;}
    void closeNativeAdmission(){nativeAdmissionClosed=true;}

    public UUID userId() {
        if(!Instant.now().isBefore(expiresAt))
            throw new SecurityException("Authenticated principal expired");
        if(nativeAdmission!=null && (nativeAdmissionClosed || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.getSynchronizations().contains(nativeAdmission)))
            throw new SecurityException("Native principal outside admitted transaction");
        return userId;
    }
}

package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Global IAM owner of encrypted email identities, proof challenges and delivery outbox.
 * REGISTRATION, CHECKOUT and CHANGE_EMAIL proof have different purposes.
 * An email proof never mints an OIDC session or a business permission.
 */
@Service
public class EmailIdentityService {
    private final JdbcTemplate jdbc;
    private final EmailIdentityCrypto crypto;
    // Bounded per-process KDF capacity; public ingress throttling is a separate gate.
    private static final Semaphore NATIVE_KDF = new Semaphore(4);
    private static final Argon2PasswordEncoder NATIVE_PASSWORDS =
            new Argon2PasswordEncoder(16,32,1,19456,2);

    public EmailIdentityService(JdbcTemplate jdbc, EmailIdentityCrypto crypto) {
        this.jdbc=jdbc;
        this.crypto=crypto;
    }

    public record Identity(UUID identityId, UUID userId) {}
    private record Existing(UUID id,UUID userId,String pendingReason) {}
    public record EmailVerificationStatus(boolean emailVerified) {}

    public String normalize(String email) {
        return crypto.normalize(email);
    }

    /**
     * Trusted internal registration entry point, for an email-only pending account.
     * Responses are deliberately neutral: neither userId nor existence or verification
     * state of a different, already registered account is returned.
     * Do not expose without provider/rate-limit qualification.
     */
    @Transactional
    void registerPendingEmail(String rawEmail) {
        String normalized=crypto.normalize(rawEmail);
        Identity identity=findOrProvision(normalized);
        String status=jdbc.queryForObject("""
            SELECT status FROM public.iam_user_account WHERE id=?
            """,String.class,identity.userId());
        // Do not use a public email-only registration to attach email-based proof
        // to an existing ACTIVE (possibly OIDC-linked) account.
        if ("PENDING".equals(status)) {
            queueChallenge(identity.identityId(),"REGISTRATION",true);
        }
    }

    /**
     * Internal Native enrollment only. Never adopt an existing checkout, legacy
     * or OIDC account. The pending credential row is the reservation marker.
     * Do not expose until ingress limits and delivery admission are qualified.
     */
    @Transactional
    void registerNativeEmail(String rawEmail) {
        String normalized=crypto.normalize(rawEmail);
        byte[] lookup=crypto.lookup(normalized);
        lockEmailStripe(lookup);
        Identity existing=jdbc.query("""
            SELECT id,user_id FROM public.iam_email_identity WHERE active_lookup_hmac=?
            """,rs->rs.next()?new Identity(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class)):null,lookup);
        if(existing!=null) {
            // Lock account then re-read eligibility; never use the unlocked hint
            // as permission to enqueue another proof.
            String status=jdbc.query("""
                SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE
                """,rs->rs.next()?rs.getString(1):null,existing.userId());
            if("PENDING".equals(status) && nativePending(existing.userId())
                    && eligibleNativePendingIdentity(existing.identityId(),existing.userId()))
                queueChallenge(existing.identityId(),"NATIVE_REGISTRATION",true);
            return;
        }
        Boolean legacy=jdbc.query("""
            SELECT 1 FROM public.iam_user_account WHERE email_normalized=? AND status<>'DELETED'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),normalized);
        if(Boolean.TRUE.equals(legacy))return;
        // Do not resurrect a historical address in this bounded slice.
        Boolean historical=jdbc.query("""
            SELECT 1 FROM public.iam_email_identity WHERE lookup_hmac=? AND lifecycle_state='HISTORICAL'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),lookup);
        if(Boolean.TRUE.equals(historical))return;
        UUID userId=UUID.randomUUID(), identityId=UUID.randomUUID();
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
            INSERT INTO public.iam_user_account
                (id,status,principal_kind,created_at,updated_at,row_version)
            VALUES (?,'PENDING','HUMAN',?,?,0)
            """,userId,now,now);
        jdbc.update("""
            INSERT INTO public.iam_email_identity
                (id,user_id,lookup_hmac,email_envelope,created_at,
                 lifecycle_state,pending_reason,active_lookup_hmac,pending_owner_id)
            VALUES (?,?,?,?,?,'PENDING','REGISTRATION',?,?)
            """,identityId,userId,lookup,crypto.encrypt(normalized),now,lookup,userId);
        jdbc.update("""
            INSERT INTO public.iam_native_credential(user_id,status,created_at)
            VALUES (?,'PENDING',?)
            """,userId,now);
        queueChallenge(identityId,"NATIVE_REGISTRATION",true);
    }

    private boolean nativePending(UUID userId) {
        return Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM public.iam_native_credential WHERE user_id=? AND status='PENDING'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId));
    }

    private boolean eligibleNativePendingIdentity(UUID identityId,UUID userId) {
        return Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM public.iam_email_identity e
            JOIN public.iam_user_account u ON u.id=e.user_id
            WHERE e.id=? AND e.user_id=? AND e.pending_owner_id=u.id
              AND e.lifecycle_state='PENDING' AND e.pending_reason='REGISTRATION'
              AND e.verified_at IS NULL AND u.status='PENDING'
              AND u.principal_kind='HUMAN' AND u.external_subject IS NULL
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),
                identityId,userId));
    }

    /** Password selected by the mailbox holder, never at initial request. */
    @Transactional
    void confirmNativeRegistration(UUID challengeId,String proof,String password) {
        if(challengeId==null || proof==null || proof.length()<32 || proof.length()>256)
            throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid registration proof");
        validateNativePassword(password);
        // KDF before acquiring database row locks. Recheck proof and eligibility
        // in the owning transaction; any failed credential write rolls proof back.
        String hash=withNativeKdf(()->NATIVE_PASSWORDS.encode(password));
        UUID userId=verifyForPurpose(challengeId,proof,"NATIVE_REGISTRATION");
        int changed=jdbc.update("""
            UPDATE public.iam_native_credential
            SET status='ACTIVE',password_hash=?,credential_version=1,password_changed_at=?
            WHERE user_id=? AND status='PENDING' AND password_hash IS NULL
            """,hash,Timestamp.from(Instant.now()),userId);
        if(changed!=1)throw new SecurityException("Native registration unavailable");
    }

    private record NativeCredential(UUID userId, UUID identityId, String hash, long version) {}

    private NativeCredential activeNativeCredential(byte[] lookup) {
        return jdbc.query("""
            SELECT u.id,e.id,c.password_hash,c.credential_version
            FROM public.iam_user_account u
            JOIN public.iam_native_credential c ON c.user_id=u.id
            JOIN public.iam_email_identity e ON e.current_owner_id=u.id
            WHERE e.active_lookup_hmac=? AND e.lifecycle_state='CURRENT'
              AND e.verified_at IS NOT NULL AND u.status='ACTIVE'
              AND u.principal_kind='HUMAN' AND u.external_subject IS NULL
              AND c.status='ACTIVE'
            """,rs->rs.next()?new NativeCredential(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getString(3),rs.getLong(4)):null,lookup);
    }

    private boolean lockActiveNativeAccount(UUID userId) {
        return Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM public.iam_user_account
            WHERE id=? AND status='ACTIVE' AND principal_kind='HUMAN'
              AND external_subject IS NULL FOR UPDATE
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId));
    }

    /** Neutral internal response; does not create an account or a session. */
    @Transactional
    void requestNativePasswordReset(String rawEmail) {
        byte[] lookup=crypto.lookup(crypto.normalize(rawEmail));
        NativeCredential hint=activeNativeCredential(lookup);
        if(hint==null || !lockActiveNativeAccount(hint.userId()))return;
        NativeCredential current=activeNativeCredential(lookup);
        if(current==null || !current.userId().equals(hint.userId())
                || !current.identityId().equals(hint.identityId()))return;
        queueChallenge(current.identityId(),"PASSWORD_RESET",true);
    }

    /** Internal change by current password proof, not an authenticated HTTP API.
     * A future session-bound adapter must also verify the same actor and session
     * in this transaction before exposing this operation.
     */
    @Transactional
    void changeNativePassword(String rawEmail,String oldPassword,String newPassword) {
        changeNativePasswordInternal(null,rawEmail,oldPassword,newPassword);
    }

    /** Only the session-bound overload is eligible for a future HTTP adapter. */
    @Transactional
    void changeNativePassword(VerifiedActor actor,String rawEmail,String oldPassword,String newPassword) {
        if(actor==null || !actor.isNative())throw new SecurityException("Native session required");
        changeNativePasswordInternal(actor.userId(),rawEmail,oldPassword,newPassword);
    }

    private void changeNativePasswordInternal(UUID expectedUser,String rawEmail,String oldPassword,String newPassword) {
        validateNativePassword(newPassword);
        if(oldPassword==null || oldPassword.length()>256)
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        byte[] lookup=crypto.lookup(crypto.normalize(rawEmail));
        NativeCredential hint=activeNativeCredential(lookup);
        if(hint==null || (expectedUser!=null && !expectedUser.equals(hint.userId()))
                || !withNativeKdf(()->NATIVE_PASSWORDS.matches(oldPassword,hint.hash())))
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        String replacement=withNativeKdf(()->NATIVE_PASSWORDS.encode(newPassword));
        if(!lockActiveNativeAccount(hint.userId()))
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        NativeCredential current=activeNativeCredential(lookup);
        if(current==null || !current.userId().equals(hint.userId())
                || !current.identityId().equals(hint.identityId())
                || current.version()!=hint.version() || !current.hash().equals(hint.hash()))
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Credentials changed");
        replaceNativePassword(current.userId(),current.version(),replacement,Timestamp.from(Instant.now()));
    }

    /** Reset proof is distinct from registration, checkout and email change. */
    @Transactional
    void confirmNativePasswordReset(UUID challengeId,String proof,String newPassword) {
        if(challengeId==null || proof==null || proof.length()<32 || proof.length()>256)
            throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid reset proof");
        validateNativePassword(newPassword);
        String replacement=withNativeKdf(()->NATIVE_PASSWORDS.encode(newPassword));
        UUID userId=jdbc.query("""
            SELECT e.user_id FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE c.id=? AND c.purpose='PASSWORD_RESET'
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,challengeId);
        if(userId==null || !lockActiveNativeAccount(userId))
            throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid reset proof");
        byte[] supplied=crypto.tokenHash(proof);
        UUID identityId=jdbc.query("""
            SELECT email_identity_id,token_sha256,expires_at,consumed_at,purpose,
                   native_credential_version
            FROM public.iam_email_verification_challenge WHERE id=? FOR UPDATE
            """,rs->{
                if(!rs.next() || rs.getTimestamp(4)!=null
                        || !rs.getTimestamp(3).toInstant().isAfter(Instant.now())
                        || !"PASSWORD_RESET".equals(rs.getString(5))
                        || !MessageDigest.isEqual(supplied,rs.getBytes(2)))
                    throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid reset proof");
                return rs.getObject(1,UUID.class);
            },challengeId);
        Long generation=jdbc.query("""
            SELECT c.credential_version FROM public.iam_native_credential c
            JOIN public.iam_email_identity e ON e.current_owner_id=c.user_id
            JOIN public.iam_email_verification_challenge p ON p.email_identity_id=e.id
            WHERE c.user_id=? AND c.status='ACTIVE' AND e.id=?
              AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL
              AND p.id=? AND p.native_credential_version=c.credential_version
            """,rs->rs.next()?rs.getLong(1):null,userId,identityId,challengeId);
        if(generation==null)throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid reset proof");
        Timestamp now=Timestamp.from(Instant.now());
        int consumed=jdbc.update("""
            UPDATE public.iam_email_verification_challenge SET consumed_at=?
            WHERE id=? AND consumed_at IS NULL AND expires_at>?
            """,now,challengeId,now);
        if(consumed!=1)throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid reset proof");
        replaceNativePassword(userId,generation,replacement,now);
        proofEvent(challengeId,identityId,userId,"PASSWORD_RESET",now);
    }

    private void replaceNativePassword(UUID userId,long generation,String replacement,Timestamp now) {
        int changed=jdbc.update("""
            UPDATE public.iam_native_credential
            SET password_hash=?,credential_version=credential_version+1,password_changed_at=?
            WHERE user_id=? AND status='ACTIVE' AND credential_version=?
            """,replacement,now,userId,generation);
        if(changed!=1)throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Credentials changed");
        invalidatePasswordResetProofs(userId,now);
        jdbc.update("""
            UPDATE public.iam_native_session SET revoked_at=?
            WHERE user_id=? AND revoked_at IS NULL
            """,now,userId);
    }

    private void invalidatePasswordResetProofs(UUID userId,Timestamp now) {
        jdbc.update("""
            UPDATE public.iam_email_delivery_outbox SET state='FAILED'
            WHERE state='PENDING' AND challenge_id IN (
              SELECT c.id FROM public.iam_email_verification_challenge c
              JOIN public.iam_email_identity e ON e.id=c.email_identity_id
              WHERE e.user_id=? AND c.purpose='PASSWORD_RESET' AND c.consumed_at IS NULL)
            """,userId);
        jdbc.update("""
            UPDATE public.iam_email_verification_challenge SET consumed_at=?
            WHERE purpose='PASSWORD_RESET' AND consumed_at IS NULL
              AND email_identity_id IN (SELECT id FROM public.iam_email_identity WHERE user_id=?)
            """,now,userId);
    }

    private static void validateNativePassword(String password) {
        if(password==null || password.length()>256
                || password.codePointCount(0,password.length())<15
                || password.codePointCount(0,password.length())>128)
            throw new IllegalArgumentException("Password length must be 15 to 128 characters");
    }

    private static <T> T withNativeKdf(java.util.function.Supplier<T> operation) {
        if(!NATIVE_KDF.tryAcquire())throw new IamLifecycleException(IamLifecycleException.Code.CREDENTIAL_BUSY,"Password verification busy");
        try {return operation.get();}
        finally {NATIVE_KDF.release();}
    }

    /** Account row remains locked until the caller's session issuance commits. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    NativeLogin authenticateNativeForSession(String rawEmail,String password) {
        if(password==null || password.length()>256)
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        byte[] lookup;
        try {lookup=crypto.lookup(crypto.normalize(rawEmail));}
        catch(IllegalArgumentException ex) {throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");}
        NativeCredential hint=activeNativeCredential(lookup);
        String candidate=hint==null?DummyPassword.HASH:hint.hash();
        boolean matches=withNativeKdf(()->NATIVE_PASSWORDS.matches(password,candidate));
        if(hint==null || !matches || !lockActiveNativeAccount(hint.userId()))
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        NativeCredential current=activeNativeCredential(lookup);
        if(current==null || !current.userId().equals(hint.userId())
                || !current.identityId().equals(hint.identityId())
                || current.version()!=hint.version() || !current.hash().equals(hint.hash()))
            throw new IamAccessException(IamAccessException.Code.INVALID_CREDENTIALS,"Invalid credentials");
        return new NativeLogin(current.userId(),current.version());
    }

    record NativeLogin(UUID userId,long credentialVersion) {}
    private static final class DummyPassword {
        private static final String HASH=NATIVE_PASSWORDS.encode(UUID.randomUUID().toString());
    }

    /** Internal credential check, not authentication/session issuance. */
    boolean matchesNativePassword(String rawEmail,String password) {
        if(password==null || password.length()>256)return false;
        String normalized=crypto.normalize(rawEmail);
        String hash=jdbc.query("""
            SELECT c.password_hash FROM public.iam_native_credential c
            JOIN public.iam_user_account u ON u.id=c.user_id
            JOIN public.iam_email_identity e ON e.current_owner_id=u.id
            WHERE e.active_lookup_hmac=? AND e.lifecycle_state='CURRENT'
              AND e.verified_at IS NOT NULL AND u.status='ACTIVE'
              AND u.principal_kind='HUMAN' AND u.external_subject IS NULL
              AND c.status='ACTIVE'
            """,rs->rs.next()?rs.getString(1):null,crypto.lookup(normalized));
        // Not a public login API. M2 must add dummy-hash timing protection,
        // shared throttling and a final generation/account recheck at issuance.
        return hash!=null && withNativeKdf(()->NATIVE_PASSWORDS.matches(password,hash));
    }

    /**
     * An existing ACTIVE OIDC-linked user may bind an initial email, but may not
     * replace an existing email through this method. Address changes belong to R2.5B.
     * Stripe -> account is the acquisition order; the email lookup is global.
     */
    @Transactional
    public EmailVerificationStatus requestInitialVerification(VerifiedActor actor,String rawEmail) {
        if(actor==null)throw new SecurityException("Verified principal required");
        String normalized=crypto.normalize(rawEmail);
        byte[] lookup=crypto.lookup(normalized);
        lockEmailStripe(lookup);
        UUID userId=actor.userId();
        boolean activeAndLinked=jdbc.query("""
            SELECT 1 FROM public.iam_user_account
            WHERE id=? AND status='ACTIVE' AND external_subject IS NOT NULL
              AND length(trim(external_subject))>0 FOR UPDATE
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId);
        if(!activeAndLinked)throw new SecurityException("Active OIDC-linked identity required");

        // In a pre-cutover populated database, never claim another account's
        // legacy plaintext email just because the encrypted identity is absent.
        boolean legacyCollision=jdbc.query("""
            SELECT 1 FROM public.iam_user_account
            WHERE email_normalized=? AND id<>? AND status<>'DELETED'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),
                normalized,userId);
        if(legacyCollision)throw new SecurityException("Email registration unavailable");

        List<Identity> collision=jdbc.query("""
            SELECT id,user_id FROM public.iam_email_identity WHERE active_lookup_hmac=?
            """,(rs,n)->new Identity(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class)),lookup);
        if(!collision.isEmpty()&&!collision.getFirst().userId().equals(userId))
            throw new SecurityException("Email registration unavailable");

        List<UUID> owned=jdbc.query("""
            SELECT id FROM public.iam_email_identity
            WHERE user_id=? AND lifecycle_state IN ('CURRENT','PENDING')
            """,(rs,n)->rs.getObject(1,UUID.class),userId);

        UUID identityId;
        if(!collision.isEmpty()) {
            identityId=collision.getFirst().identityId();
            String state=jdbc.query("""
                SELECT lifecycle_state,pending_reason,verified_at
                FROM public.iam_email_identity WHERE id=? AND user_id=?
                """,rs->{
                    if(!rs.next())return "UNAVAILABLE";
                    if("CURRENT".equals(rs.getString(1)) && rs.getTimestamp(3)!=null)
                        return "VERIFIED";
                    if("PENDING".equals(rs.getString(1))
                            && "REGISTRATION".equals(rs.getString(2))
                            && rs.getTimestamp(3)==null)
                        return "INITIAL_PENDING";
                    return "UNAVAILABLE";
                },identityId,userId);
            if("VERIFIED".equals(state))return new EmailVerificationStatus(true);
            if(!"INITIAL_PENDING".equals(state) || owned.size()!=1
                    || !owned.contains(identityId))
                throw new SecurityException("Email change requires separate verification process");
        } else {
            if(!owned.isEmpty())
                throw new SecurityException("Email change requires separate verification process");
            identityId=UUID.randomUUID();
            jdbc.update("""
                INSERT INTO public.iam_email_identity
                  (id,user_id,lookup_hmac,email_envelope,created_at,
                    lifecycle_state,pending_reason,active_lookup_hmac,pending_owner_id)
                VALUES (?,?,?,?,?,'PENDING','REGISTRATION',?,?)
                """,identityId,userId,lookup,crypto.encrypt(normalized),
                Timestamp.from(Instant.now()),lookup,userId);
        }
        queueChallenge(identityId,"REGISTRATION",true);
        return new EmailVerificationStatus(false);
    }

    /** Self read only: verified_at is the source of truth, not a duplicated flag. */
    @Transactional(readOnly=true)
    public EmailVerificationStatus myVerificationStatus(VerifiedActor actor) {
        if(actor==null)throw new SecurityException("Verified principal required");
        UUID userId=actor.userId();
        String status=jdbc.query("""
            SELECT status FROM public.iam_user_account WHERE id=?
            """,rs->rs.next()?rs.getString(1):null,userId);
        if(!"ACTIVE".equals(status))
            throw new SecurityException("Active account required");
        boolean verified=jdbc.query("""
            SELECT 1 FROM public.iam_email_identity
            WHERE user_id=? AND lifecycle_state='CURRENT' AND verified_at IS NOT NULL
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId);
        return new EmailVerificationStatus(verified);
    }

    /**
     * Existing checkout compatibility: no account claim happens here.
     * The caller (AUTOORDER) owns linking orders AFTER this proof has committed.
     */
    @Transactional
    public Identity findOrProvision(String normalizedEmail) {
        return findOrProvisionInternal(normalizedEmail,false,null);
    }

    /** Internal lock hint only. Acquire the email stripe BEFORE either account.
     * Caller must lock seller and returned account in UUID order, then use
     * findOrProvisionForManualOrder in the same transaction.
     */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public UUID lockManualCheckoutAccountHint(String email) {
        String normalized=crypto.normalize(email);
        byte[] lookup=crypto.lookup(normalized);
        lockEmailStripe(lookup);
        UUID active=jdbc.query("SELECT user_id FROM public.iam_email_identity WHERE active_lookup_hmac=?",
            rs->rs.next()?rs.getObject(1,UUID.class):null,lookup);
        if(active!=null)return active;
        return jdbc.query("SELECT id FROM public.iam_user_account WHERE email_normalized=? AND status<>'DELETED'",
            rs->rs.next()?rs.getObject(1,UUID.class):null,normalized);
    }

    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Identity findOrProvisionForManualOrder(String email,UUID expectedAccount) {
        return findOrProvisionInternal(email,true,expectedAccount);
    }

    private Identity findOrProvisionInternal(String normalizedEmail,boolean manual,UUID expectedAccount) {
        String normalized=crypto.normalize(normalizedEmail);
        byte[] lookup=crypto.lookup(normalized);
        lockEmailStripe(lookup);
        List<Existing> found=jdbc.query("""
            SELECT id,user_id,pending_reason FROM public.iam_email_identity
            WHERE active_lookup_hmac=?
            """,(rs,n)->new Existing(rs.getObject(1,UUID.class),
                 rs.getObject(2,UUID.class),rs.getString(3)),lookup);
        if(!found.isEmpty()) {
            // Checkout cannot prove a CHANGE_EMAIL candidate via CHECKOUT token.
            if ("CHANGE_EMAIL".equals(found.getFirst().pendingReason()))
                throw new SecurityException("Email temporarily unavailable");
            if(manual&&!java.util.Objects.equals(expectedAccount,found.getFirst().userId()))
                throw new SecurityException("Checkout contact identity changed");
            assertNotDisabled(found.getFirst().userId());
            if(nativePending(found.getFirst().userId()))
                throw new SecurityException("Email temporarily unavailable");
            return new Identity(found.getFirst().id(),found.getFirst().userId());
        }
        // Legacy identity compatibility; no implicit login or order claim.
        List<UUID> legacy=jdbc.query("""
            SELECT id FROM public.iam_user_account WHERE email_normalized=?
              AND status <> 'DELETED'
            """,(rs,n)->rs.getObject(1,UUID.class),normalized);
        if(manual&&!java.util.Objects.equals(expectedAccount,legacy.isEmpty()?null:legacy.getFirst()))
            throw new SecurityException("Checkout contact identity changed");
        UUID userId=legacy.isEmpty()?UUID.randomUUID():legacy.getFirst();
        assertNotDisabledIfPresent(legacy);
        UUID identityId=UUID.randomUUID();
        if(legacy.isEmpty()) {
            Timestamp now=Timestamp.from(Instant.now());
            jdbc.update("""
                INSERT INTO public.iam_user_account
                  (id,status,created_at,updated_at,row_version)
                VALUES (?,'PENDING',?,?,0)
                """,userId,now,now);
        }
        jdbc.update("""
            INSERT INTO public.iam_email_identity
              (id,user_id,lookup_hmac,email_envelope,created_at,
               lifecycle_state,pending_reason,active_lookup_hmac,pending_owner_id)
            VALUES (?,?,?,?,?,'PENDING','REGISTRATION',?,?)
            """,identityId,userId,lookup,crypto.encrypt(normalized),
                Timestamp.from(Instant.now()),lookup,userId);
        return new Identity(identityId,userId);
    }

    /** Email-change status never reveals the new email value or cross-account existence. */
    public record EmailChangeStatus(boolean currentEmailVerified,boolean pendingEmailVerified) {}
    private record Pending(UUID id,byte[] lookup) {}

    /**
     * Account-scoped request for a different email: active previous email remains
     * intact until the successor proves ownership of the new mailbox.
     */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    void lockNativeEmailChangeAddress(String rawNewEmail) {
        lockEmailStripe(crypto.lookup(crypto.normalize(rawNewEmail)));
    }

    @Transactional
    public EmailChangeStatus requestEmailChange(VerifiedActor actor,String rawNewEmail) {
        if(actor!=null && actor.isNative())
            throw new SecurityException("Use native session email-change boundary");
        return requestEmailChangeInternal(actor,rawNewEmail);
    }

    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    EmailChangeStatus requestNativeEmailChange(VerifiedActor actor,String rawNewEmail) {
        if(actor==null || !actor.isNative())throw new SecurityException("Native session required");
        return requestEmailChangeInternal(actor,rawNewEmail);
    }

    private EmailChangeStatus requestEmailChangeInternal(VerifiedActor actor,String rawNewEmail) {
        if(actor==null)throw new SecurityException("Verified principal required");
        String normalized=crypto.normalize(rawNewEmail);
        byte[] lookup=crypto.lookup(normalized);
        lockEmailStripe(lookup);
        UUID userId=actor.userId();
        lockActiveEmailAccount(actor,userId);
        UUID current=jdbc.query("""
            SELECT id FROM public.iam_email_identity
            WHERE current_owner_id=? AND lifecycle_state='CURRENT' AND verified_at IS NOT NULL
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,userId);
        if(current==null)
            throw new SecurityException("First email must be verified before changing address");
        byte[] currentLookup=jdbc.queryForObject("""
            SELECT lookup_hmac FROM public.iam_email_identity WHERE id=?
            """,byte[].class,current);
        if(MessageDigest.isEqual(currentLookup,lookup))
            return new EmailChangeStatus(true,false);

        boolean legacyCollision=Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM public.iam_user_account
            WHERE email_normalized=? AND id<>? AND status<>'DELETED'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),normalized,userId));
        if(legacyCollision)throw new IamAccessException(IamAccessException.Code.EMAIL_UNAVAILABLE,"Email unavailable");

        // Existing ACTIVE claim, including another user's pending proposal, is protected.
        UUID activeOwner=jdbc.query("""
            SELECT user_id FROM public.iam_email_identity WHERE active_lookup_hmac=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,lookup);
        if(activeOwner!=null&&!activeOwner.equals(userId))
            throw new IamAccessException(IamAccessException.Code.EMAIL_UNAVAILABLE,"Email unavailable");

        Pending oldPending=jdbc.query("""
            SELECT id,lookup_hmac FROM public.iam_email_identity
            WHERE pending_owner_id=? AND lifecycle_state='PENDING'
            """,rs->rs.next()?new Pending(rs.getObject(1,UUID.class),rs.getBytes(2)):null,userId);
        if(oldPending!=null && MessageDigest.isEqual(oldPending.lookup(),lookup)) {
            queueChallenge(oldPending.id(),"CHANGE_EMAIL",true);
            return new EmailChangeStatus(true,false);
        }
        if(activeOwner!=null)throw new IamAccessException(IamAccessException.Code.EMAIL_UNAVAILABLE,"Email already claimed");

        if(oldPending!=null) {
            invalidatePendingEmailChange(oldPending.id());
            jdbc.update("""
                UPDATE public.iam_email_identity
                SET lifecycle_state='HISTORICAL',pending_reason=NULL,
                    active_lookup_hmac=NULL,pending_owner_id=NULL
                WHERE id=? AND pending_owner_id=?
                """,oldPending.id(),userId);
            lifecycleEvent(oldPending.id(),userId,"CHANGE_CANCELLED");
        }
        UUID proposed=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.iam_email_identity
              (id,user_id,lookup_hmac,email_envelope,created_at,
               lifecycle_state,pending_reason,active_lookup_hmac,pending_owner_id)
            VALUES (?,?,?,?,?,'PENDING','CHANGE_EMAIL',?,?)
            """,proposed,userId,lookup,crypto.encrypt(normalized),
            Timestamp.from(Instant.now()),lookup,userId);
        lifecycleEvent(proposed,userId,"CHANGE_REQUESTED");
        queueChallenge(proposed,"CHANGE_EMAIL",true);
        return new EmailChangeStatus(true,false);
    }

    @Transactional
    public void cancelEmailChange(VerifiedActor actor) {
        if(actor==null)throw new SecurityException("Verified principal required");
        UUID userId=actor.userId();
        lockActiveEmailAccount(actor,userId);
        UUID pending=jdbc.query("""
            SELECT id FROM public.iam_email_identity
            WHERE pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,userId);
        if(pending==null)return;
        invalidatePendingEmailChange(pending);
        int updated=jdbc.update("""
            UPDATE public.iam_email_identity
            SET lifecycle_state='HISTORICAL',pending_reason=NULL,
                active_lookup_hmac=NULL,pending_owner_id=NULL
            WHERE id=? AND pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
            """,pending,userId);
        if(updated!=1)throw new IllegalStateException("Concurrent email cancellation");
        lifecycleEvent(pending,userId,"CHANGE_CANCELLED");
    }

    /** Proof must be bound to the verified same principal as the change request. */
    @Transactional
    public EmailChangeStatus confirmEmailChange(VerifiedActor actor,UUID challengeId,String token) {
        if(actor==null||challengeId==null||token==null||token.length()<32||token.length()>256)
            throw new SecurityException("Verified principal and challenge required");
        UUID userId=actor.userId();
        // Account lock before challenge. Registration/checkout may lock their own
        // challenge first but cannot have CHANGE_EMAIL purpose for that identity.
        lockActiveEmailAccount(actor,userId);
        byte[] suppliedHash=crypto.tokenHash(token);
        UUID identityId=jdbc.query("""
            SELECT c.email_identity_id,c.token_sha256,c.consumed_at,c.expires_at,c.purpose
            FROM public.iam_email_verification_challenge c WHERE c.id=? FOR UPDATE
            """,rs->{
                if(!rs.next() || rs.getTimestamp(3)!=null ||
                   !rs.getTimestamp(4).toInstant().isAfter(Instant.now()) ||
                   !"CHANGE_EMAIL".equals(rs.getString(5)) ||
                   !MessageDigest.isEqual(suppliedHash,rs.getBytes(2)))
                    throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid or expired email change proof");
                return rs.getObject(1,UUID.class);
            },challengeId);
        UUID ownedPending=jdbc.query("""
            SELECT id FROM public.iam_email_identity
            WHERE id=? AND pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
              AND lifecycle_state='PENDING' AND verified_at IS NULL
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,identityId,userId);
        if(ownedPending==null)
            throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Email change is no longer pending");
        UUID current=jdbc.query("""
            SELECT id FROM public.iam_email_identity
            WHERE current_owner_id=? AND lifecycle_state='CURRENT' AND verified_at IS NOT NULL
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,userId);
        if(current==null)throw new SecurityException("Current verified email required");
        Timestamp now=Timestamp.from(Instant.now());
        // Change the two identity states atomically, preserving historical ciphertext
        // and FK identity for existing orders.
        int retired=jdbc.update("""
            UPDATE public.iam_email_identity
            SET lifecycle_state='HISTORICAL',active_lookup_hmac=NULL,
                current_owner_id=NULL
            WHERE id=? AND current_owner_id=?
            """,current,userId);
        if(retired!=1)throw new IllegalStateException("Current email changed concurrently");
        int activated=jdbc.update("""
            UPDATE public.iam_email_identity
            SET lifecycle_state='CURRENT',pending_reason=NULL,
                pending_owner_id=NULL,current_owner_id=?,verified_at=?
            WHERE id=? AND pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
            """,userId,now,identityId,userId);
        if(activated!=1)throw new IllegalStateException("New email changed concurrently");
        // Important for pre-cutover legacy: never reuse old address as an account
        // identity after it is HISTORICAL.
        jdbc.update("""
            UPDATE public.iam_user_account
            SET email_normalized=NULL,row_version=row_version+1,updated_at=?
            WHERE id=? AND email_normalized IS NOT NULL
            """,now,userId);
        jdbc.update("""
            UPDATE public.iam_email_verification_challenge
            SET consumed_at=? WHERE id=? AND consumed_at IS NULL
            """,now,challengeId);
        proofEvent(challengeId,identityId,userId,"CHANGE_EMAIL",now);
        lifecycleEvent(identityId,userId,"CHANGE_CONFIRMED");
        if(actor.isNative()) {
            int changed=jdbc.update("""
                UPDATE public.iam_native_credential SET credential_version=credential_version+1
                WHERE user_id=? AND status='ACTIVE'
                """,userId);
            if(changed!=1)throw new SecurityException("Native credentials unavailable");
            invalidatePasswordResetProofs(userId,now);
            jdbc.update("""
                UPDATE public.iam_native_session SET revoked_at=?
                WHERE user_id=? AND revoked_at IS NULL
                """,now,userId);
        }
        return new EmailChangeStatus(true,false);
    }

    private void lockActiveEmailAccount(VerifiedActor actor,UUID userId) {
        if(actor.isNative()) {
            if(!lockActiveNativeAccount(userId) || !Boolean.TRUE.equals(jdbc.query("""
                SELECT 1 FROM public.iam_native_credential WHERE user_id=? AND status='ACTIVE'
                """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId)))
                throw new SecurityException("Active native account required");
            return;
        }
        boolean valid=jdbc.query("""
            SELECT 1 FROM public.iam_user_account
            WHERE id=? AND status='ACTIVE' AND external_subject IS NOT NULL
             AND length(trim(external_subject))>0 FOR UPDATE
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId);
        if(!valid)throw new SecurityException("Active OIDC-linked account required");
    }

    private void invalidatePendingEmailChange(UUID identityId) {
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
            UPDATE public.iam_email_delivery_outbox SET state='FAILED'
            WHERE email_identity_id=? AND state='PENDING'
            """,identityId);
        jdbc.update("""
            UPDATE public.iam_email_verification_challenge SET consumed_at=?
            WHERE email_identity_id=? AND purpose='CHANGE_EMAIL' AND consumed_at IS NULL
            """,now,identityId);
    }

    private void lifecycleEvent(UUID identityId,UUID userId,String event) {
        jdbc.update("""
            INSERT INTO public.iam_email_lifecycle_event
              (id,email_identity_id,user_id,action_code,occurred_at)
            VALUES (?,?,?,?,?)
            """,UUID.randomUUID(),identityId,userId,event,Timestamp.from(Instant.now()));
    }

    private void proofEvent(UUID challengeId,UUID identityId,UUID userId,
                            String purpose,Timestamp now) {
        jdbc.update("""
            INSERT INTO public.iam_email_verification_event
              (id,challenge_id,email_identity_id,user_id,purpose,occurred_at)
            VALUES (?,?,?,?,?,?)
            """,UUID.randomUUID(),challengeId,identityId,userId,purpose,now);
    }

    /** Checkout uses an explicitly CHECKOUT-only challenge. */
    @Transactional
    public void queueVerification(UUID identityId) {
        queueChallenge(identityId,"CHECKOUT",false);
    }

    private void queueChallenge(UUID identityId,String purpose,boolean cooldown) {
        if(identityId==null)throw new IllegalArgumentException("Identity required");
        // Serialize delivery admission against IAM deletion. Both trusted
        // writers lock the account before touching challenges/outbox.
        UUID identityOwner=jdbc.query("""
                SELECT user_id FROM public.iam_email_identity WHERE id=?
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,identityId);
        if(identityOwner==null)throw new SecurityException("Email identity unavailable");
        String status=jdbc.query("""
                SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE
                """,rs->rs.next()?rs.getString(1):null,identityOwner);
        if(!"ACTIVE".equals(status) && !"PENDING".equals(status))
            throw new SecurityException("Account not eligible for email delivery");
        if(nativePending(identityOwner) != "NATIVE_REGISTRATION".equals(purpose))
            throw new SecurityException("Email proof purpose unavailable");
        if("NATIVE_REGISTRATION".equals(purpose)
                && !eligibleNativePendingIdentity(identityId,identityOwner))
            throw new SecurityException("Native registration unavailable");
        Long resetGeneration=null;
        if("PASSWORD_RESET".equals(purpose)) {
            resetGeneration=jdbc.query("""
                SELECT c.credential_version FROM public.iam_native_credential c
                JOIN public.iam_email_identity e ON e.current_owner_id=c.user_id
                JOIN public.iam_user_account u ON u.id=c.user_id
                WHERE c.user_id=? AND c.status='ACTIVE' AND e.id=?
                  AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL
                  AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
                  AND u.external_subject IS NULL
                """,rs->rs.next()?rs.getLong(1):null,identityOwner,identityId);
            if(resetGeneration==null)throw new SecurityException("Password reset unavailable");
        }
        String identityState=jdbc.query("""
                SELECT lifecycle_state FROM public.iam_email_identity
                WHERE id=? AND user_id=?
                """,rs->rs.next()?rs.getString(1):null,identityId,identityOwner);
        if(!"CURRENT".equals(identityState) && !"PENDING".equals(identityState))
            throw new SecurityException("Inactive email identity");
        Instant now=Instant.now();
        if(cooldown) {
            Integer recent=jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_verification_challenge
                WHERE email_identity_id=? AND purpose=?
                  AND consumed_at IS NULL AND expires_at>?
                  AND created_at>?
                """,Integer.class,identityId,purpose,Timestamp.from(now),
                    Timestamp.from(now.minus(60,ChronoUnit.SECONDS)));
            if(recent!=null&&recent>0)return;
        }
        String token=crypto.token();
        UUID challengeId=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.iam_email_verification_challenge
              (id,email_identity_id,token_sha256,token_envelope,expires_at,created_at,purpose,
               native_credential_version)
            VALUES (?,?,?,?,?,?,?,?)
            """,challengeId,identityId,crypto.tokenHash(token),
                crypto.encrypt(token),
                Timestamp.from(now.plus(15,ChronoUnit.MINUTES)),
                Timestamp.from(now),purpose,resetGeneration);
        jdbc.update("""
            INSERT INTO public.iam_email_delivery_outbox
              (id,challenge_id,email_identity_id,state,next_attempt_at,created_at)
            VALUES (?,?,?,'PENDING',?,?)
            """,UUID.randomUUID(),challengeId,identityId,
                Timestamp.from(now),Timestamp.from(now));
    }

    /** Proof of CHECKOUT email possession, never an OIDC authentication/session. */
    @Transactional
    public UUID verifyEmail(UUID challengeId,String presentedToken) {
        return verifyForPurpose(challengeId,presentedToken,"CHECKOUT");
    }

    /** Proof of initial signup/linked OIDC email. No user identifier is returned. */
    @Transactional
    boolean verifyRegistration(UUID challengeId,String presentedToken) {
        verifyForPurpose(challengeId,presentedToken,"REGISTRATION");
        return true;
    }

    private UUID verifyForPurpose(UUID challengeId,String presentedToken,String requiredPurpose) {
        if(challengeId==null || presentedToken==null || presentedToken.length()<32 ||
                presentedToken.length()>256)throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid challenge");
        byte[] hash=crypto.tokenHash(presentedToken);
        // IAM deletion holds the user row before invalidating challenges.
        // Resolve a non-locking identity hint, then acquire locks in identical
        // order: account -> challenge -> identity; validate the challenge again
        // after waiting so a deletion can never be bypassed by a stale hint.
        UUID hintedUserId=jdbc.query("""
            SELECT i.user_id
            FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity i ON i.id=c.email_identity_id
            WHERE c.id=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,challengeId);
        if(hintedUserId==null)throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid challenge");
        String status=jdbc.query("""
            SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,hintedUserId);
        if(status==null)throw new SecurityException("Account unavailable");
        if(nativePending(hintedUserId) != "NATIVE_REGISTRATION".equals(requiredPurpose))
            throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid challenge purpose");
        UUID identityId=jdbc.query("""
            SELECT email_identity_id,token_sha256,expires_at,consumed_at,purpose
            FROM public.iam_email_verification_challenge WHERE id=? FOR UPDATE
            """,rs->{
                if(!rs.next()||rs.getTimestamp(4)!=null||
                        !rs.getTimestamp(3).toInstant().isAfter(Instant.now())||
                        !requiredPurpose.equals(rs.getString(5))||
                        !MessageDigest.isEqual(hash,rs.getBytes(2)))
                    throw new IamAccessException(IamAccessException.Code.INVALID_PROOF,"Invalid or expired challenge");
                return rs.getObject(1,UUID.class);
            },challengeId);
        UUID userId=jdbc.queryForObject("""
            SELECT user_id FROM public.iam_email_identity WHERE id=?
            """,UUID.class,identityId);
        if(!hintedUserId.equals(userId))throw new SecurityException("Challenge ownership changed");
        if("NATIVE_REGISTRATION".equals(requiredPurpose)
                && !eligibleNativePendingIdentity(identityId,userId))
            throw new SecurityException("Native registration unavailable");
        if(!"ACTIVE".equals(status) && !"PENDING".equals(status))
            throw new SecurityException("Account not eligible for verification");
        String stateAndPurpose=jdbc.query("""
            SELECT lifecycle_state,pending_reason FROM public.iam_email_identity WHERE id=?
            """,rs->{
                if(!rs.next())throw new SecurityException("Email identity unavailable");
                String state=rs.getString(1),reason=rs.getString(2);
                if("HISTORICAL".equals(state) || "CHANGE_EMAIL".equals(reason) ||
                   ("REGISTRATION".equals(requiredPurpose) && !"PENDING".equals(state)))
                    throw new SecurityException("Email identity is not eligible for this proof");
                return state;
            },identityId);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("UPDATE public.iam_email_verification_challenge SET consumed_at=? WHERE id=?",
                now,challengeId);
        if("PENDING".equals(stateAndPurpose)) {
            // A newly proved registration/checkout email becomes CURRENT.
            int promoted=jdbc.update("""
                UPDATE public.iam_email_identity
                SET lifecycle_state='CURRENT',pending_reason=NULL,
                    pending_owner_id=NULL,current_owner_id=?,verified_at=?
                WHERE id=? AND lifecycle_state='PENDING' AND pending_reason='REGISTRATION'
                """,userId,now,identityId);
            if(promoted!=1)throw new SecurityException("Email identity admission changed");
        } else {
            jdbc.update("""
                UPDATE public.iam_email_identity
                SET verified_at=COALESCE(verified_at,?) WHERE id=? AND lifecycle_state='CURRENT'
                """,now,identityId);
        }
        jdbc.update("""
            UPDATE public.iam_user_account
            SET status='ACTIVE',updated_at=? WHERE id=? AND status='PENDING'
            """,now,userId);
        proofEvent(challengeId,identityId,userId,requiredPurpose,now);
        return userId;
    }

    private void lockEmailStripe(byte[] lookup) {
        int bucket=Math.floorMod(Arrays.hashCode(lookup),256);
        Integer locked=jdbc.queryForObject(
            "SELECT bucket FROM public.iam_email_identity_lock WHERE bucket=? FOR UPDATE",
            Integer.class,bucket);
        if(locked==null || locked!=bucket)
            throw new IllegalStateException("Identity lock stripe missing");
    }

    private void assertNotDisabledIfPresent(List<UUID> legacy) {
        if(!legacy.isEmpty())assertNotDisabled(legacy.getFirst());
    }

    private void assertNotDisabled(UUID userId) {
        String status=jdbc.queryForObject(
            "SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE",
            String.class,userId);
        if(!"ACTIVE".equals(status)&&!"PENDING".equals(status))
            throw new SecurityException("Account unavailable");
    }
}

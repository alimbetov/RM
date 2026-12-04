package kz.rm.iam;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Function;

/**
 * Native service boundary, deliberately not an HTTP authentication filter.
 * Every admitted callback joins one writable transaction and holds the account
 * row fence through commit. Never pass a raw caller UUID across a transport.
 * Independent transaction/async callbacks are not admitted by this contract.
 */
@Service
public class NativeSessionService {
    private static final Duration IDLE=Duration.ofMinutes(30);
    private static final Duration ABSOLUTE=Duration.ofHours(12);
    private final JdbcTemplate jdbc;
    private final EmailIdentityService emails;
    private final EmailIdentityCrypto crypto;
    private final String keyBase64;
    private final String keyId;

    public NativeSessionService(JdbcTemplate jdbc,EmailIdentityService emails,EmailIdentityCrypto crypto,
            @Value("${RM_IAM_NATIVE_SESSION_KEY_BASE64:}") String keyBase64,
            @Value("${RM_IAM_NATIVE_SESSION_KEY_ID:v1}") String keyId) {
        this.jdbc=jdbc;this.emails=emails;this.crypto=crypto;
        this.keyBase64=keyBase64;this.keyId=keyId;
    }

    public static final class LoginSession {
        private final String token;
        private final Instant expiresAt;
        private LoginSession(String token,Instant expiresAt){this.token=token;this.expiresAt=expiresAt;}
        public String token(){return token;}
        public Instant expiresAt(){return expiresAt;}
        @Override public String toString(){return "LoginSession[REDACTED]";}
    }
    private record Session(UUID id,UUID userId,Instant lastActivity,Instant expiresAt) {}

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public LoginSession login(String email,String password) {
        // Account lock acquired by credentials service after bounded KDF and
        // held in this transaction until session insert commits.
        var credential=emails.authenticateNativeForSession(email,password);
        String token=crypto.token();
        Instant now=Instant.now(), expires=now.plus(ABSOLUTE);
        jdbc.update("""
            INSERT INTO public.iam_native_session
                (id,user_id,token_digest,digest_key_id,credential_version,created_at,last_activity_at,expires_at)
            VALUES (?,?,?,?,?,?,?,?)
            """,UUID.randomUUID(),credential.userId(),digest(token),keyId,
                credential.credentialVersion(),Timestamp.from(now),Timestamp.from(now),Timestamp.from(expires));
        return new LoginSession(token,expires);
    }

    /**
     * Service-level authenticated execution, not an HTTP endpoint.
     * The operation must be synchronous, use REQUIRED/MANDATORY transactions,
     * and must not export the actor, raw UUID authority, or start independent work.
     */
    @Transactional
    public <T> T withActor(String token,Function<VerifiedActor,T> operation) {
        return withActorAndAccounts(token,java.util.Set.of(),operation);
    }

    /** Native analytical admission retains the account fence across the bounded snapshot. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED,
            propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW,timeout=180)
    public <T> T withActorReadCommitted(String token,Function<VerifiedActor,T> operation) {
        return withActorAndAccounts(token,java.util.Set.of(),operation);
    }

    /** Dedicated synchronous diagnostic admission. No actor escapes this transaction. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ,
            propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public <T> T withActorRepeatableRead(String token,Function<VerifiedActor,T> operation) {
        return withActorAndAccounts(token,java.util.Set.of(),operation);
    }

    /**
     * Trusted application adapter supplies the complete set of participating
     * account IDs for multi-account commands before any actor/workspace lock.
     * IDs are lock hints only, never a permission or an identity claim.
     */
    @Transactional
    public <T> T withActorAndAccounts(String token,java.util.Set<UUID> participants,
                                      Function<VerifiedActor,T> operation) {
        if(participants==null || participants.size()>100 || participants.stream().anyMatch(java.util.Objects::isNull)
                || operation==null || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new SecurityException("Writable session transaction required");
        byte[] digest=digest(token);
        UUID userId=hint(digest);
        if(userId==null)throw new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
        var ordered=new java.util.TreeSet<UUID>(participants);
        ordered.add(userId);
        for(UUID id:ordered) {
            if(!lockAccount(id))throw new IamAccessException(IamAccessException.Code.ACCESS_DENIED,"Account unavailable");
        }
        Session session=eligibleSession(digest,userId);
        Instant now=Instant.now();
        if(session==null || !now.isBefore(session.expiresAt()) || !now.isBefore(session.lastActivity().plus(IDLE)))
            throw new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
        int touched=jdbc.update("""
            UPDATE public.iam_native_session SET last_activity_at=?
            WHERE id=? AND revoked_at IS NULL
            """,Timestamp.from(now.isBefore(session.lastActivity())?session.lastActivity():now),session.id());
        if(touched!=1)throw new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
        TransactionSynchronization marker=new TransactionSynchronization(){};
        TransactionSynchronizationManager.registerSynchronization(marker);
        Instant idleExpiry=now.plus(IDLE);
        VerifiedActor actor=new VerifiedActor(userId,
                idleExpiry.isBefore(session.expiresAt())?idleExpiry:session.expiresAt(),marker);
        try {return operation.apply(actor);}
        finally {actor.closeNativeAdmission();}
    }

    /** Idempotent logout even for expired sessions. Same account fence as admission. */
    @Transactional
    public void logout(String token) {
        if(token==null || !token.matches("[A-Za-z0-9_-]{43}"))return;
        byte[] digest=digest(token);
        UUID userId=hint(digest);
        if(userId==null || !lockAccount(userId))return;
        jdbc.update("""
            UPDATE public.iam_native_session SET revoked_at=?
            WHERE user_id=? AND token_digest=? AND digest_key_id=? AND revoked_at IS NULL
            """,Timestamp.from(Instant.now()),userId,digest,keyId);
    }

    public record SessionView(UUID id,Instant createdAt,Instant lastActivityAt,Instant expiresAt,boolean current) {}

    /** Only the authenticated account's currently usable sessions; no digests. */
    @Transactional
    public java.util.List<SessionView> mySessions(String token) {
        byte[] currentDigest=digest(token);
        return withActor(token,actor->{
            Instant now=Instant.now();
            return jdbc.query("""
                SELECT s.id,s.created_at,s.last_activity_at,s.expires_at,s.token_digest
                FROM public.iam_native_session s
                JOIN public.iam_native_credential c ON c.user_id=s.user_id
                WHERE s.user_id=? AND s.revoked_at IS NULL
                  AND s.digest_key_id=? AND s.credential_version=c.credential_version
                  AND s.expires_at>? AND s.last_activity_at>?
                ORDER BY s.created_at DESC,s.id
                """,(rs,n)->new SessionView(rs.getObject(1,UUID.class),
                    rs.getTimestamp(2).toInstant(),rs.getTimestamp(3).toInstant(),
                    rs.getTimestamp(4).toInstant(),
                    java.security.MessageDigest.isEqual(currentDigest,rs.getBytes(5))),
                actor.userId(),keyId,Timestamp.from(now),Timestamp.from(now.minus(IDLE)));
        });
    }

    /** Revoke another or current session of the same account; foreign IDs never mutate. */
    @Transactional
    public void revokeOwnSession(String token,UUID sessionId) {
        if(sessionId==null)throw new IllegalArgumentException("Session required");
        withActor(token,actor->{
            UUID userId=actor.userId();
            int updated=jdbc.update("""
                UPDATE public.iam_native_session SET revoked_at=?
                WHERE id=? AND user_id=? AND revoked_at IS NULL
                """,Timestamp.from(Instant.now()),sessionId,userId);
            if(updated==0 && !Boolean.TRUE.equals(jdbc.query("""
                SELECT 1 FROM public.iam_native_session WHERE id=? AND user_id=?
                """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),sessionId,userId)))
                throw new IamAccessException(IamAccessException.Code.ACCESS_DENIED,"Session unavailable");
            return null;
        });
    }

    @Transactional
    public void logoutAll(String token) {
        withActor(token,actor->{
            jdbc.update("""
                UPDATE public.iam_native_session SET revoked_at=?
                WHERE user_id=? AND revoked_at IS NULL
                """,Timestamp.from(Instant.now()),actor.userId());
            return null;
        });
    }

    /** Stripe before account: same ordering as registration and OIDC email change. */
    @Transactional
    public EmailIdentityService.EmailChangeStatus requestEmailChange(String token,String newEmail) {
        // Validate token format/key before taking a stripe. A failed admission rolls back.
        digest(token);
        emails.lockNativeEmailChangeAddress(newEmail);
        return withActor(token,actor->emails.requestNativeEmailChange(actor,newEmail));
    }

    @Transactional
    public EmailIdentityService.EmailChangeStatus confirmEmailChange(String token,UUID challengeId,String proof) {
        return withActor(token,actor->emails.confirmEmailChange(actor,challengeId,proof));
    }

    @Transactional
    public void cancelEmailChange(String token) {
        withActor(token,actor->{emails.cancelEmailChange(actor);return null;});
    }

    /** Session holder may change only their own password. No userId input. */
    @Transactional
    public void changePassword(String token,String email,String oldPassword,String newPassword) {
        withActor(token,actor->{emails.changeNativePassword(actor,email,oldPassword,newPassword);return null;});
    }

    /** HTTP preflight only. Never returns an actor or touches session activity. */
    @Transactional(readOnly=true)
    public void verifySessionCookie(String token) {
        byte[] digest=digest(token);
        UUID userId=hint(digest);
        Session session=userId==null?null:eligibleSession(digest,userId);
        Instant now=Instant.now();
        if(session==null || !now.isBefore(session.expiresAt())
                || !now.isBefore(session.lastActivity().plus(IDLE)))
            throw new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
    }

    /** Pseudonymous quota subject only; never a principal or authority. */
    @Transactional(readOnly=true)
    String rateSubject(String token) {
        byte[] digest=digest(token);
        UUID userId=hint(digest);
        return userId==null?"invalid-session":userId.toString();
    }

    private Session eligibleSession(byte[] digest,UUID userId) {
        return jdbc.query("""
            SELECT s.id,s.user_id,s.last_activity_at,s.expires_at
            FROM public.iam_native_session s
            JOIN public.iam_native_credential c ON c.user_id=s.user_id
            JOIN public.iam_user_account u ON u.id=s.user_id
            WHERE s.token_digest=? AND s.digest_key_id=? AND s.user_id=?
              AND s.revoked_at IS NULL AND c.status='ACTIVE'
              AND s.credential_version=c.credential_version
              AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
              AND u.external_subject IS NULL
              AND EXISTS (SELECT 1 FROM public.iam_email_identity e
                WHERE e.current_owner_id=u.id AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL)
            """,rs->rs.next()?new Session(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getTimestamp(3).toInstant(),rs.getTimestamp(4).toInstant()):null,digest,keyId,userId);
    }

    private UUID hint(byte[] digest) {
        return jdbc.query("""
            SELECT user_id FROM public.iam_native_session WHERE token_digest=? AND digest_key_id=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,digest,keyId);
    }
    private boolean lockAccount(UUID userId) {
        return Boolean.TRUE.equals(jdbc.query("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",
                (org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),userId));
    }
    private byte[] digest(String token) {
        if(token==null || !token.matches("[A-Za-z0-9_-]{43}"))
            throw new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
        try {
            byte[] key=Base64.getDecoder().decode(keyBase64);
            if(key.length!=32 || keyId==null || !keyId.matches("[A-Za-z0-9_-]{1,32}"))
                throw new IllegalStateException("Native session key unavailable");
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return mac.doFinal(("rm:iam:native-session:v1:"+token).getBytes(StandardCharsets.UTF_8));
        } catch(Exception ex) {throw new IllegalStateException("Native session key unavailable",ex);}
    }
}

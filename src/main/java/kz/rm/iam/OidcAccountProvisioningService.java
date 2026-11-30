package kz.rm.iam;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * R3.1A: explicit operator-approved registration, NOT an implicit login/JIT path.
 * No public HTTP route. One trusted issuer, dedicated human registration client,
 * no identity merge by email, no roles or memberships minted. Feature disabled
 * until provider, retention and historical identity reconciliation are admitted.
 */
@Service
@ConditionalOnProperty(name="rm.iam.oidc-provisioning.enabled",havingValue="true")
public class OidcAccountProvisioningService {
    private final JdbcTemplate jdbc;
    private final JwtDecoder decoder;
    private final PlatformAdminGovernanceService governance;
    private final EmailIdentityCrypto crypto;
    private final String issuer,audience,client;
    private final OidcRetirementFingerprint retirement;

    public OidcAccountProvisioningService(JdbcTemplate jdbc,JwtDecoder decoder,
            PlatformAdminGovernanceService governance,EmailIdentityCrypto crypto,
            @Value("${rm.security.oidc.issuer:}") String issuer,
            @Value("${rm.security.oidc.audience:}") String audience,
            @Value("${rm.iam.oidc-provisioning.human-client-id:}") String client,
            @Value("${RM_IAM_OIDC_REGISTRATION_KEY_BASE64:}") String key,
            @Value("${rm.iam.oidc-provisioning.history-reconciled:false}") boolean historyReconciled) {
        this.jdbc=jdbc;this.decoder=decoder;this.governance=governance;this.crypto=crypto;
        if(!historyReconciled||issuer.isBlank()||!issuer.startsWith("https://")
                ||audience.isBlank()||client.isBlank())
            throw new IllegalStateException("OIDC registration admission incomplete");
        this.issuer=issuer;this.audience=audience;this.client=client;
        this.retirement=new OidcRetirementFingerprint(issuer,key);
    }

    public record Receipt(UUID accountId,UUID approvedBy,Instant approvedAt) {}

    /** Service-owned READ COMMITTED transaction. Invoke only from an explicitly
     * admitted operator flow, never a generic authentication filter. */
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public Receipt approve(VerifiedActor administrator,String candidateAccessToken) {
        if(administrator==null)throw new SecurityException("Verified administrator required");
        Jwt proof=verify(candidateAccessToken);
        String subject=proof.getSubject();
        UUID admin=humanAdministrator(administrator);
        retirement.requireIndexKey(jdbc,false);
        requireFresh(proof);administrator.userId();
        String fingerprint=retirement.fingerprint(subject);
        // activeAdministrator holds the existing global admin guard until commit.
        // A receipt cannot be rewritten even after its account is deleted.
        Receipt existing=jdbc.query("""
                SELECT account_id,approved_by,approved_at
                FROM public.iam_oidc_registration_receipt WHERE subject_fingerprint=?
                """,rs->rs.next()?new Receipt(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                        rs.getTimestamp(3).toInstant()):null,fingerprint);
        if(existing!=null){
            if(!admin.equals(existing.approvedBy())||!activeLinked(existing.accountId(),subject))
                throw new SecurityException("OIDC registration unavailable");
            requireFresh(proof);administrator.userId();
            return existing;
        }
        // Do not claim legacy accounts, even if the JWT email matches.
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*)>0 FROM public.iam_user_account WHERE external_subject=?
                """,Boolean.class,subject)))throw new SecurityException("OIDC registration unavailable");
        denyRetiredSubject(fingerprint);
        requireFresh(proof);administrator.userId();
        UUID account=UUID.randomUUID();
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO public.iam_user_account
                (id,external_subject,status,principal_kind,created_at,updated_at,row_version)
                VALUES (?,?,'ACTIVE','HUMAN',?,?,0)
                """,account,subject,now,now);
        jdbc.update("""
                INSERT INTO public.iam_oidc_registration_receipt
                (subject_fingerprint,account_id,approved_by,approved_at)
                VALUES (?,?,?,?)
                """,fingerprint,account,admin,now);
        // Read DB precision so an exact retry returns the identical receipt.
        return jdbc.queryForObject("""
                SELECT account_id,approved_by,approved_at
                FROM public.iam_oidc_registration_receipt WHERE subject_fingerprint=?
                """,(rs,n)->new Receipt(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getTimestamp(3).toInstant()),fingerprint);
    }

    private boolean activeLinked(UUID account,String subject){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*)=1 FROM public.iam_user_account
                WHERE id=? AND external_subject=? AND status='ACTIVE' AND principal_kind='HUMAN'
                """,Boolean.class,account,subject));
    }

    public record HistoryProgress(int indexed,boolean pending) {}
    private record HistoricalSubject(UUID event,byte[] envelope) {}

    /** Bounded, restartable migration of retained revocation history.
     * Serialized with operator registration by the existing administrator guard.
     * Does not claim that history absent before this upgrade has been recovered. */
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public HistoryProgress reconcileRetiredSubjects(VerifiedActor administrator,int limit){
        if(limit<1||limit>500)throw new IllegalArgumentException("History batch must be 1..500");
        humanAdministrator(administrator);
        retirement.requireIndexKey(jdbc,true);
        var rows=jdbc.query("""
                SELECT o.deletion_event_id,o.provider_subject_envelope
                FROM public.iam_deletion_oidc_revocation_outbox o
                WHERE NOT EXISTS(SELECT 1 FROM public.iam_oidc_retired_subject r
                                 WHERE r.deletion_event_id=o.deletion_event_id)
                ORDER BY o.deletion_event_id LIMIT ?
                """,(rs,n)->new HistoricalSubject(rs.getObject(1,UUID.class),rs.getBytes(2)),limit);
        for(var row:rows){
            String retired;
            try{retired=crypto.decryptOidcSubject(row.envelope());}
            catch(RuntimeException ex){throw new SecurityException("OIDC registration history unavailable");}
            if(retired==null||retired.isBlank())throw new SecurityException("OIDC registration history unavailable");
            retirement.append(jdbc,row.event(),retired,Timestamp.from(Instant.now()));
        }
        administrator.userId();
        return new HistoryProgress(rows.size(),historyPending());
    }

    private UUID humanAdministrator(VerifiedActor administrator){
        UUID admin=governance.activeAdministrator(administrator);
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*)=1 FROM public.iam_user_account
                WHERE id=? AND principal_kind='HUMAN'
                """,Boolean.class,admin)))throw new SecurityException("Human administrator required");
        administrator.userId();
        return admin;
    }

    private boolean historyPending(){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(
                  SELECT 1 FROM public.iam_deletion_oidc_revocation_outbox o
                  WHERE NOT EXISTS(SELECT 1 FROM public.iam_oidc_retired_subject r
                                   WHERE r.deletion_event_id=o.deletion_event_id))
                """,Boolean.class));
    }

    private void denyRetiredSubject(String fingerprint){
        // The preceding live-account lookup and this fresh READ COMMITTED
        // check fail closed in either commit order of legacy deletion.
        // No per-registration decryption of historical identity envelopes.
        if(historyPending())throw new SecurityException("OIDC registration history requires reconciliation");
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.iam_oidc_retired_subject WHERE subject_fingerprint=?)
                """,Boolean.class,fingerprint)))throw new SecurityException("OIDC registration unavailable");
    }

    private Jwt verify(String token){
        if(token==null||token.isBlank()||token.length()>16384)
            throw new SecurityException("Registration proof required");
        Jwt jwt;
        try{jwt=decoder.decode(token);}
        catch(JwtException ex){throw new SecurityException("Registration proof verification failed");}
        String sub=jwt.getSubject();
        Object use=jwt.getClaims().get("token_use");
        if(jwt.getIssuer()==null||!issuer.equals(jwt.getIssuer().toString())
                ||!List.of(audience).equals(jwt.getAudience())
                ||!client.equals(jwt.getClaimAsString("azp"))
                ||!"Bearer".equals(jwt.getClaims().get("typ"))
                ||(use!=null&&!"access".equals(use))
                ||sub==null||sub.isBlank()||sub.length()>255||sub.chars().anyMatch(Character::isISOControl))
            throw new SecurityException("Registration proof not admitted");
        requireFresh(jwt);
        return jwt;
    }

    private static void requireFresh(Jwt proof){
        Instant now=Instant.now(),issued=proof.getIssuedAt(),expiry=proof.getExpiresAt();
        if(issued==null||expiry==null||issued.isAfter(now)||!now.isBefore(expiry)
                ||issued.isBefore(now.minusSeconds(900))||!expiry.isAfter(issued)
                ||expiry.isAfter(issued.plusSeconds(900)))
            throw new SecurityException("Registration proof expired or outside freshness policy");
    }

}

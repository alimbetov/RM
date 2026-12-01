package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.Set;

/** Recipient-issued proof of intent, not a login credential or membership grant.
 * Only a tenant OWNER can redeem; the recipient must separately accept enrollment.
 * Native session locks both participants in UUID order before workspace admission.
 */
@Service
public class TenantInvitationCodeService {
    private final JdbcTemplate jdbc;
    private final EmailIdentityCrypto crypto;
    private final TenantAuthorization authorization;
    private final TenantRoleService roles;
    private final TenantMemberEnrollmentService enrollment;
    public TenantInvitationCodeService(JdbcTemplate jdbc,EmailIdentityCrypto crypto,TenantAuthorization authorization,
                                        TenantRoleService roles,TenantMemberEnrollmentService enrollment){
        this.jdbc=jdbc;this.crypto=crypto;this.authorization=authorization;this.roles=roles;this.enrollment=enrollment;
    }
    public record ShareCode(String token,Instant expiresAt){
        @Override public String toString(){return "ShareCode[REDACTED]";}
    }
    @Transactional
    public ShareCode issue(VerifiedActor actor,UUID tenant){
        if(actor==null||!actor.isNative()||tenant==null)throw new SecurityException("Native account required");
        UUID user=actor.userId();
        authorization.lockActorAndTenant(user,tenant);
        boolean available=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.iam_workspace w
             JOIN public.iam_tenant_rbac_config c ON c.tenant_id=w.id
             WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE' AND c.enforced=TRUE)
            """,Boolean.class,tenant));
        if(!available)throw new SecurityException("Invitation unavailable");
        actor.userId();
        Instant now=Instant.now(),expiry=now.plusSeconds(600);
        String token=crypto.token();byte[] digest=digest(token);
        int changed=jdbc.update("""
            UPDATE public.iam_member_share_code SET tenant_id=?,token_digest=?,issued_at=?,expires_at=?,consumed_at=NULL
            WHERE user_id=?
            """,tenant,digest,Timestamp.from(now),Timestamp.from(expiry),user);
        if(changed==0)jdbc.update("""
            INSERT INTO public.iam_member_share_code(user_id,tenant_id,token_digest,issued_at,expires_at)
            VALUES (?,?,?,?,?)
            """,user,tenant,digest,Timestamp.from(now),Timestamp.from(expiry));
        return new ShareCode(token,expiry);
    }
    /** Internal lock hint only; no public user lookup and no grant. */
    @Transactional(readOnly=true)
    Set<UUID> participants(UUID tenant,String token){
        UUID target=target(tenant,token);
        return target==null?Set.of():Set.of(target);
    }
    @Transactional
    public TenantMemberEnrollmentService.Member redeem(VerifiedActor owner,UUID tenant,String token){
        if(owner==null||!owner.isNative()||tenant==null)throw new SecurityException("Native owner required");
        UUID target=target(tenant,token);
        if(target==null||target.equals(owner.userId()))throw new SecurityException("Invitation unavailable");
        roles.lockAndAuthorizeWithTarget(owner.userId(),tenant,target);
        owner.userId();
        Instant now=Instant.now();
        int consumed=jdbc.update("""
            UPDATE public.iam_member_share_code SET consumed_at=?
            WHERE user_id=? AND tenant_id=? AND token_digest=? AND consumed_at IS NULL AND expires_at>?
            """,Timestamp.from(now),target,tenant,digest(token),Timestamp.from(now));
        if(consumed!=1)throw new SecurityException("Invitation unavailable");
        // Any failure rolls back code consumption as well as enrollment.
        return enrollment.invite(owner,tenant,target);
    }
    @Transactional
    public void revoke(VerifiedActor actor){
        if(actor==null||!actor.isNative())throw new SecurityException("Native account required");
        UUID user=actor.userId();
        jdbc.update("DELETE FROM public.iam_member_share_code WHERE user_id=?",user);
    }
    private UUID target(UUID tenant,String token){
        return jdbc.query("""
            SELECT user_id FROM public.iam_member_share_code
            WHERE tenant_id=? AND token_digest=? AND consumed_at IS NULL AND expires_at>?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,digest(token),Timestamp.from(Instant.now()));
    }
    private byte[] digest(String token){
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException("Invalid invitation code");
        return crypto.tokenHash("rm:iam:member-share:v1:"+token);
    }
}

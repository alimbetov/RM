package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Global account suspension/restoration for verified active PLATFORM_ADMIN actors.
 * Account status UPDATE is fenced against every command's account row lock.
 * Active organization OWNER accounts cannot be suspended until ownership
 * has been safely relinquished in all their organizations.
 */
@Service
public class GlobalAccountStatusService {
    private final JdbcTemplate jdbc;

    public GlobalAccountStatusService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void suspendAccount(VerifiedActor admin, UUID targetUserId) {
        changeStatus(admin,targetUserId,false);
    }

    @Transactional
    public void restoreAccount(VerifiedActor admin, UUID targetUserId) {
        changeStatus(admin,targetUserId,true);
    }

    private void changeStatus(VerifiedActor admin, UUID targetUserId, boolean restore) {
        if (admin == null) throw new SecurityException("Verified administrator required");
        UUID adminId = admin.userId();
        if (targetUserId == null) throw new IllegalArgumentException("Target account required");
        if (adminId.equals(targetUserId))
            throw new SecurityException("Platform administrator cannot change own account status");

        GlobalAdminAccountFence.lockParticipants(jdbc,adminId,targetUserId);
        GlobalAdminAccountFence.lockGuard(jdbc);
        admin.userId();
        String adminStatus = jdbc.query("""
                SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE
                """,rs -> rs.next() ? rs.getString(1) : null,adminId);
        if (!"ACTIVE".equals(adminStatus)) throw new SecurityException("Administrator inactive");
        String authority = jdbc.query("""
                SELECT role FROM public.iam_global_role_assignment
                WHERE user_id=? AND role='PLATFORM_ADMIN' AND revoked_at IS NULL FOR UPDATE
                """,rs -> rs.next() ? rs.getString(1) : null,adminId);
        if (!"PLATFORM_ADMIN".equals(authority))
            throw new IamAccessException(IamAccessException.Code.ACCESS_DENIED,"Active global administrator required");

        String current = jdbc.query("""
                SELECT status FROM public.iam_user_account WHERE id=? FOR UPDATE
                """,rs -> rs.next() ? rs.getString(1) : null,targetUserId);
        if (current == null) throw new IamAccessException(IamAccessException.Code.ACCESS_DENIED,"Target account unavailable");
        String desired = restore ? "ACTIVE" : "SUSPENDED";
        if (desired.equals(current)) return;
        String expected = restore ? "SUSPENDED" : "ACTIVE";
        if (!expected.equals(current))
            throw new IamLifecycleException(IamLifecycleException.Code.ACCOUNT_STATE_CONFLICT,"Unsupported account status transition");

        if (!restore) {
            Integer ownerMemberships = jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_org_membership
                    WHERE user_id=? AND role='OWNER' AND status='ACTIVE'
                    """,Integer.class,targetUserId);
            if (ownerMemberships != null && ownerMemberships > 0)
                throw new IamAccessException(IamAccessException.Code.OWNER_TRANSFER_REQUIRED,"Active owner must relinquish ownership before suspension");
            Integer platformAdmins = jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_global_role_assignment
                    WHERE user_id=? AND role='PLATFORM_ADMIN' AND revoked_at IS NULL
                    """,Integer.class,targetUserId);
            if (platformAdmins != null && platformAdmins > 0)
                throw new IamAccessException(IamAccessException.Code.ADMIN_REVOCATION_REQUIRED,"Platform administrator role must be revoked before suspension");
        }

        int updated = jdbc.update("""
                UPDATE public.iam_user_account
                SET status=?,row_version=row_version+1,updated_at=?
                WHERE id=? AND status=?
                """,desired,Timestamp.from(Instant.now()),targetUserId,current);
        if (updated != 1) throw new IamLifecycleException(IamLifecycleException.Code.ACCOUNT_STATE_CONFLICT,"Concurrent account status transition");
        if(!restore) {
            jdbc.update("""
                UPDATE public.iam_native_session SET revoked_at=?
                WHERE user_id=? AND revoked_at IS NULL
                """,Timestamp.from(Instant.now()),targetUserId);
            // Invalidate any outstanding reset proof before restoration can
            // make the account eligible again. Future sessions use this fence.
            jdbc.update("""
                UPDATE public.iam_native_credential
                SET credential_version=credential_version+1
                WHERE user_id=? AND status='ACTIVE'
                """,targetUserId);
            jdbc.update("""
                UPDATE public.iam_email_delivery_outbox SET state='FAILED'
                WHERE state='PENDING' AND challenge_id IN (
                  SELECT c.id FROM public.iam_email_verification_challenge c
                  JOIN public.iam_email_identity e ON e.id=c.email_identity_id
                  WHERE e.user_id=? AND c.purpose='PASSWORD_RESET' AND c.consumed_at IS NULL)
                """,targetUserId);
            jdbc.update("""
                UPDATE public.iam_email_verification_challenge SET consumed_at=?
                WHERE purpose='PASSWORD_RESET' AND consumed_at IS NULL
                  AND email_identity_id IN (SELECT id FROM public.iam_email_identity WHERE user_id=?)
                """,Timestamp.from(Instant.now()),targetUserId);
            // Native identity changes must not survive a global suspension.
            // Keep the current verified mailbox and historical identity IDs.
            if(Boolean.TRUE.equals(jdbc.query("""
                SELECT 1 FROM public.iam_native_credential WHERE user_id=? AND status='ACTIVE'
                """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),targetUserId))) {
                var pending=jdbc.query("""
                    SELECT id FROM public.iam_email_identity
                    WHERE pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
                    """,(rs,n)->rs.getObject(1,UUID.class),targetUserId);
                for(UUID identity:pending) {
                    Timestamp now=Timestamp.from(Instant.now());
                    jdbc.update("""
                        UPDATE public.iam_email_delivery_outbox SET state='FAILED'
                        WHERE email_identity_id=? AND state='PENDING'
                        """,identity);
                    jdbc.update("""
                        UPDATE public.iam_email_verification_challenge SET consumed_at=?
                        WHERE email_identity_id=? AND consumed_at IS NULL
                        """,now,identity);
                    int retired=jdbc.update("""
                        UPDATE public.iam_email_identity SET lifecycle_state='HISTORICAL',
                            pending_reason=NULL,pending_owner_id=NULL,active_lookup_hmac=NULL
                        WHERE id=? AND pending_owner_id=? AND pending_reason='CHANGE_EMAIL'
                        """,identity,targetUserId);
                    if(retired!=1)throw new IllegalStateException("Concurrent email cancellation");
                    jdbc.update("""
                        INSERT INTO public.iam_email_lifecycle_event
                          (id,email_identity_id,user_id,action_code,occurred_at)
                        VALUES (?,?,?,'CHANGE_CANCELLED',?)
                        """,UUID.randomUUID(),identity,targetUserId,now);
                }
            }
        }
        jdbc.update("""
                INSERT INTO public.iam_account_status_event
                  (id,actor_user_id,target_user_id,from_status,to_status,occurred_at)
                VALUES (?,?,?,?,?,?)
                """,UUID.randomUUID(),adminId,targetUserId,current,desired,Timestamp.from(Instant.now()));
    }
}

package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Internal invitation/acceptance process for pre-existing, authentication-eligible RM accounts.
 * No email transport is performed: an invitee explicitly accepts using VerifiedActor.
 * OWNER administers membership; functional grants remain in TenantRoleService.
 */
@Service
public class TenantMemberEnrollmentService {
    private final JdbcTemplate jdbc;
    private final TenantRoleService roleService;

    public TenantMemberEnrollmentService(JdbcTemplate jdbc, TenantRoleService roleService) {
        this.jdbc = jdbc;
        this.roleService = roleService;
    }

    public record Member(UUID userId, String membershipRole, String status) {}
    public record Invitation(UUID invitationId,UUID tenantId,UUID userId,long generation,
                             String status,long rowVersion,Instant createdAt,Instant decidedAt){}
    private static final String INVITATION_SELECT="""
        SELECT invitation_id,tenant_id,user_id,generation,status,row_version,created_at,decided_at
        FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?
        """;
    private Invitation invitation(java.sql.ResultSet rs)throws java.sql.SQLException{
        Timestamp decided=rs.getTimestamp(8);
        return new Invitation(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
            rs.getObject(3,UUID.class),rs.getLong(4),rs.getString(5),rs.getLong(6),
            rs.getTimestamp(7).toInstant(),decided==null?null:decided.toInstant());
    }
    private Invitation latest(UUID tenant,UUID user){
        return jdbc.query(INVITATION_SELECT+" ORDER BY generation DESC LIMIT 1",
            rs->rs.next()?invitation(rs):null,tenant,user);
    }
    @Transactional
    public Invitation inviteVersioned(VerifiedActor owner,UUID tenant,UUID user){
        invite(owner,tenant,user);
        Invitation result=latest(tenant,user);
        if(result==null||!"PENDING".equals(result.status()))throw new IllegalStateException("IAM_INVITATION_MISSING");
        return result;
    }
    @Transactional(readOnly=true)
    public List<Invitation> pendingInvitations(VerifiedActor recipient){
        if(recipient==null)throw new SecurityException("Verified actor required");
        UUID user=recipient.userId();
        return jdbc.query("""
            SELECT i.invitation_id,i.tenant_id,i.user_id,i.generation,i.status,i.row_version,i.created_at,i.decided_at
            FROM public.iam_member_invitation i
            JOIN public.iam_workspace w ON w.id=i.tenant_id
            JOIN public.iam_org_membership m ON m.organization_id=w.organization_id AND m.user_id=i.user_id
            JOIN public.iam_user_account u ON u.id=i.user_id
            WHERE i.user_id=? AND i.status='PENDING' AND m.status='INVITED'
              AND w.kind='ORGANIZATION' AND u.principal_kind='HUMAN'
              AND EXISTS(SELECT 1 FROM public.iam_tenant_rbac_config c WHERE c.tenant_id=w.id AND c.enforced=TRUE)
              AND m.role='MEMBER' AND w.status='ACTIVE' AND u.status='ACTIVE'
            ORDER BY i.created_at,i.invitation_id
            """,(rs,n)->invitation(rs),user);
    }
    private Invitation createInitialInvitation(UUID tenant,UUID user,UUID owner){
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.iam_member_invitation
            (invitation_id,tenant_id,user_id,generation,status,invited_by,created_at,row_version)
            VALUES(?,?,?,1,'PENDING',?,?,0)
            """,id,tenant,user,owner,Timestamp.from(Instant.now()));
        return latest(tenant,user);
    }

    @Transactional
    public Member invite(VerifiedActor owner, UUID tenantId, UUID employeeUserId) {
        if (owner == null || employeeUserId == null)
            throw new SecurityException("Verified owner and employee required");
        UUID ownerId = owner.userId();
        if (ownerId.equals(employeeUserId))
            throw new SecurityException("Cannot invite own identity");
        // Membership INSERT takes an implicit FK lock on the employee account.
        roleService.lockAndAuthorizeWithTarget(ownerId,tenantId,employeeUserId);
        owner.userId();
        assertEnforced(tenantId);
        String accountStatus = jdbc.query("""
                SELECT status FROM public.iam_user_account
                WHERE id=? AND principal_kind='HUMAN' AND ((external_subject IS NOT NULL AND length(trim(external_subject))>0) OR (external_subject IS NULL AND EXISTS (
                    SELECT 1 FROM public.iam_native_credential c
                    JOIN public.iam_email_identity e ON e.current_owner_id=c.user_id
                    WHERE c.user_id=iam_user_account.id AND c.status='ACTIVE'
                      AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL)))
                """,rs -> rs.next() ? rs.getString(1) : null, employeeUserId);
        if (!"ACTIVE".equals(accountStatus))
            throw new SecurityException("Employee account must be active");

        UUID organizationId = organization(tenantId);
        Member existing = jdbc.query("""
                SELECT role,status FROM public.iam_org_membership
                WHERE organization_id=? AND user_id=?
                """,rs -> rs.next()
                    ? new Member(employeeUserId,rs.getString(1),rs.getString(2)) : null,
                organizationId,employeeUserId);
        if (existing != null) {
            if ("INVITED".equals(existing.status()) && "MEMBER".equals(existing.membershipRole())) {
                Invitation current=latest(tenantId,employeeUserId);
                if(current==null)createInitialInvitation(tenantId,employeeUserId,ownerId);
                else if(!"PENDING".equals(current.status()))throw new IllegalStateException("IAM_INVITATION_TERMINAL");
                return existing;
            }
            throw new IllegalStateException("Employee already has a tenant membership");
        }
        jdbc.update("""
                INSERT INTO public.iam_org_membership
                (id,organization_id,user_id,role,status,joined_at,row_version)
                VALUES (?,?,?,'MEMBER','INVITED',?,0)
                """,UUID.randomUUID(),organizationId,employeeUserId,Timestamp.from(Instant.now()));
        createInitialInvitation(tenantId,employeeUserId,ownerId);
        audit(tenantId,ownerId,employeeUserId,"MEMBER_INVITED");
        return new Member(employeeUserId,"MEMBER","INVITED");
    }

    @Transactional
    public Member accept(VerifiedActor employee, UUID tenantId) {
        return acceptInternal(employee,tenantId,null,null,null);
    }

    @Transactional
    public Member acceptVersioned(VerifiedActor employee,UUID tenantId,UUID invitationId,long generation,long expectedVersion){
        if(invitationId==null||generation<1||expectedVersion<0)throw new IllegalArgumentException("IAM_INVITATION_VERSION_REQUIRED");
        return acceptInternal(employee,tenantId,invitationId,generation,expectedVersion);
    }

    private Member acceptInternal(VerifiedActor employee,UUID tenantId,UUID invitationId,Long generation,Long expectedVersion){
        if (employee == null || tenantId == null)
            throw new SecurityException("Verified employee and tenant required");
        UUID userId = employee.userId();
        String actorStatus = jdbc.query("""
                SELECT status FROM public.iam_user_account WHERE id=? AND principal_kind='HUMAN'
                  AND ((?=FALSE AND (external_subject IS NOT NULL AND length(trim(external_subject))>0)) OR (?=TRUE AND (external_subject IS NULL AND EXISTS (
                    SELECT 1 FROM public.iam_native_credential c
                    JOIN public.iam_email_identity e ON e.current_owner_id=c.user_id
                    WHERE c.user_id=iam_user_account.id AND c.status='ACTIVE'
                      AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL)))) FOR UPDATE
                """,rs -> rs.next() ? rs.getString(1) : null,userId,employee.isNative(),employee.isNative());
        if (!"ACTIVE".equals(actorStatus)) throw new SecurityException("Employee account inactive");
        // Identical actor -> workspace lock order as TenantAuthorization.requireForCommand.
        UUID organizationId = jdbc.query("""
                SELECT organization_id FROM public.iam_workspace
                WHERE id=? AND kind='ORGANIZATION' AND status='ACTIVE' FOR UPDATE
                """,rs -> rs.next() ? rs.getObject(1,UUID.class) : null,tenantId);
        if (organizationId == null) throw new SecurityException("Tenant not active");
        employee.userId();
        assertEnforced(tenantId);

        Member membership = jdbc.query("""
                SELECT role,status FROM public.iam_org_membership
                WHERE organization_id=? AND user_id=? FOR UPDATE
                """,rs -> rs.next()
                    ? new Member(userId,rs.getString(1),rs.getString(2)) : null,
                organizationId,userId);
        if (membership == null || !"MEMBER".equals(membership.membershipRole()))
            throw new SecurityException("Employee invitation required");
        Invitation current=latest(tenantId,userId);
        if(invitationId==null){
            // Compatibility is restricted to the first invitation, never a rehire.
            if(current!=null&&current.generation()!=1)throw new SecurityException("IAM_VERSIONED_INVITATION_REQUIRED");
        }else{
            if(current==null||!current.invitationId().equals(invitationId)||current.generation()!=generation)
                throw new SecurityException("IAM_INVITATION_GENERATION_CONFLICT");
            if("ACCEPTED".equals(current.status())&&"ACTIVE".equals(membership.status())
                &&current.rowVersion()-1==expectedVersion)return membership;
            if(!"PENDING".equals(current.status())||current.rowVersion()!=expectedVersion)
                throw new IamLifecycleException(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT,"Invitation version conflict");
        }
        if ("ACTIVE".equals(membership.status())) {
            if(invitationId!=null)throw new IamLifecycleException(IamLifecycleException.Code.IAM_INVITATION_STATUS,"Invitation state conflict");
            return membership;
        }
        if(current!=null&&!"PENDING".equals(current.status()))throw new SecurityException("Invitation no longer valid");
        if (!"INVITED".equals(membership.status()))
            throw new SecurityException("Invitation no longer valid");

        int updated = jdbc.update("""
                UPDATE public.iam_org_membership
                SET status='ACTIVE',row_version=row_version+1
                WHERE organization_id=? AND user_id=? AND status='INVITED'
                """,organizationId,userId);
        if (updated != 1) throw new IllegalStateException("Concurrent invitation acceptance");
        if(current!=null && jdbc.update("""
            UPDATE public.iam_member_invitation SET status='ACCEPTED',decided_at=?,row_version=row_version+1
            WHERE invitation_id=? AND status='PENDING' AND row_version=?
            """,Timestamp.from(Instant.now()),current.invitationId(),current.rowVersion())!=1)
            throw new IamLifecycleException(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT,"Invitation version conflict");
        audit(tenantId,userId,userId,"MEMBER_JOINED");
        return new Member(userId,"MEMBER","ACTIVE");
    }

    @Transactional
    public List<Member> list(VerifiedActor owner, UUID tenantId) {
        if (owner == null) throw new SecurityException("Verified owner required");
        roleService.lockAndAuthorize(owner.userId(),tenantId);
        return jdbc.query("""
                SELECT m.user_id,m.role,m.status
                FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=?
                ORDER BY m.user_id
                """,(rs,row)->new Member(rs.getObject(1,UUID.class),
                     rs.getString(2),rs.getString(3)),tenantId);
    }

    private UUID organization(UUID tenantId) {
        return jdbc.queryForObject("""
                SELECT organization_id FROM public.iam_workspace
                WHERE id=? AND kind='ORGANIZATION' AND status='ACTIVE'
                """,UUID.class,tenantId);
    }

    private void assertEnforced(UUID tenantId) {
        boolean enabled = jdbc.query("""
                SELECT enforced FROM public.iam_tenant_rbac_config WHERE tenant_id=?
                """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs ->
                    rs.next() && rs.getBoolean(1),tenantId);
        if (!enabled)
            throw new SecurityException("Tenant RBAC must be enforced before staff onboarding");
    }

    private void audit(UUID tenantId, UUID actorId, UUID targetUserId, String action) {
        jdbc.update("""
                INSERT INTO public.iam_tenant_rbac_event
                  (tenant_id,id,actor_user_id,action_code,target_user_id,occurred_at)
                VALUES (?,?,?,?,?,?)
                """,tenantId,UUID.randomUUID(),actorId,action,targetUserId,
                Timestamp.from(Instant.now()));
    }
}

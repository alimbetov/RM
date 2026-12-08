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
    private final EmployeeResponsibilityRecoveryService recovery;
    private static final java.time.Duration INVITATION_TTL=java.time.Duration.ofDays(7);
    private boolean postgres;

    public TenantMemberEnrollmentService(JdbcTemplate jdbc, TenantRoleService roleService,EmployeeResponsibilityRecoveryService recovery) {
        this.jdbc = jdbc;
        this.roleService = roleService;
        this.recovery=recovery;
    }

    @jakarta.annotation.PostConstruct
    void initializeClock(){
        postgres=Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)c->
            c.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("postgresql")));
    }
    private Instant decisionTime(){
        return postgres?jdbc.queryForObject("SELECT clock_timestamp()",Timestamp.class).toInstant():Instant.now();
    }
    private boolean expired(Invitation invitation,Instant now){
        return "PENDING".equals(invitation.status())&&!now.isBefore(invitation.expiresAt());
    }
    public record Member(UUID userId, String membershipRole, String status) {}
    public record Invitation(UUID invitationId,UUID tenantId,UUID userId,long generation,
                             String status,long rowVersion,Instant createdAt,Instant decidedAt,Instant expiresAt){}
    private static final String INVITATION_SELECT="""
        SELECT invitation_id,tenant_id,user_id,generation,status,row_version,created_at,decided_at,expired_at
        FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?
        """;
    private Invitation invitation(java.sql.ResultSet rs)throws java.sql.SQLException{
        Timestamp decided=rs.getTimestamp(8);
        Instant created=rs.getTimestamp(7).toInstant();
        return new Invitation(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
            rs.getObject(3,UUID.class),rs.getLong(4),rs.getTimestamp(9)==null?rs.getString(5):"EXPIRED",rs.getLong(6),
            created,decided==null?null:decided.toInstant(),created.plus(INVITATION_TTL));
    }
    private Invitation latest(UUID tenant,UUID user){
        return jdbc.query(INVITATION_SELECT+" ORDER BY generation DESC LIMIT 1",
            rs->rs.next()?invitation(rs):null,tenant,user);
    }
    /** Internal projection only: management caller has already admitted the owner
     * and the target membership under its transaction fence. No state mutation. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    Invitation latestForManagement(UUID tenant,UUID user){
        Invitation result=latest(tenant,user);
        if(result!=null&&expired(result,decisionTime()))
            return new Invitation(result.invitationId(),result.tenantId(),result.userId(),result.generation(),
                "EXPIRED",result.rowVersion(),result.createdAt(),result.decidedAt(),result.expiresAt());
        return result;
    }

    @Transactional
    public Invitation inviteVersioned(VerifiedActor owner,UUID tenant,UUID user){
        invite(owner,tenant,user);
        Invitation result=latest(tenant,user);
        if(result==null||!"PENDING".equals(result.status()))throw conflict(IamLifecycleException.Code.IAM_INVITATION_STATUS);
        if(expired(result,decisionTime()))throw conflict(IamLifecycleException.Code.IAM_INVITATION_EXPIRED);
        return result;
    }
    @Transactional(readOnly=true)
    public List<Invitation> pendingInvitations(VerifiedActor recipient){
        if(recipient==null)throw new SecurityException("Verified actor required");
        UUID user=recipient.userId();
        Instant now=decisionTime();
        return jdbc.query("""
            SELECT i.invitation_id,i.tenant_id,i.user_id,i.generation,i.status,i.row_version,i.created_at,i.decided_at,i.expired_at
            FROM public.iam_member_invitation i
            JOIN public.iam_workspace w ON w.id=i.tenant_id
            JOIN public.iam_org_membership m ON m.organization_id=w.organization_id AND m.user_id=i.user_id
            JOIN public.iam_user_account u ON u.id=i.user_id
            WHERE i.user_id=? AND i.status='PENDING' AND m.status='INVITED'
              AND w.kind='ORGANIZATION' AND u.principal_kind='HUMAN'
              AND EXISTS(SELECT 1 FROM public.iam_tenant_rbac_config c WHERE c.tenant_id=w.id AND c.enforced=TRUE)
              AND m.role='MEMBER' AND w.status='ACTIVE' AND u.status='ACTIVE'
            ORDER BY i.created_at,i.invitation_id
            """,(rs,n)->invitation(rs),user).stream().filter(i->!expired(i,now)).toList();
    }
    private Invitation createInitialInvitation(UUID tenant,UUID user,UUID owner){
        return createInvitation(tenant,user,owner,1,decisionTime());
    }
    private Invitation createInvitation(UUID tenant,UUID user,UUID owner,long generation,Instant now){
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.iam_member_invitation
            (invitation_id,tenant_id,user_id,generation,status,invited_by,created_at,row_version)
            VALUES(?,?,?,?,'PENDING',?,?,0)
            """,id,tenant,user,generation,owner,Timestamp.from(now));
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
                else if(!"PENDING".equals(current.status()))throw conflict(IamLifecycleException.Code.IAM_INVITATION_STATUS);
                else if(expired(current,decisionTime()))throw conflict(IamLifecycleException.Code.IAM_INVITATION_EXPIRED);
                return existing;
            }
            throw conflict(IamLifecycleException.Code.IAM_INVITATION_STATUS);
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
        // Historical INVITED memberships without an invitation ledger have no
        // provable expiry or generation. Only an authorized owner reissue may
        // materialize G1; a recipient cannot activate an unversioned record.
        if(current==null)throw new SecurityException("IAM_VERSIONED_INVITATION_REQUIRED");
        if(!"PENDING".equals(current.status()))throw new SecurityException("Invitation no longer valid");
        if(current!=null&&expired(current,decisionTime()))throw conflict(IamLifecycleException.Code.IAM_INVITATION_EXPIRED);
        if (!"INVITED".equals(membership.status()))
            throw new SecurityException("Invitation no longer valid");
        // G1 may be a materialized historical membership. Never infer clean
        // responsibility from a generation number. Every actual activation
        // must recheck live domain and grant state under the existing fence.
        requireRecoveryClear(tenantId,userId);

        // One decision instant after all admission checks, under the account
        // and workspace fences. The recorded acceptance must be the same
        // instant that passed the expiry check, even across the deadline.
        Instant acceptedAt=current==null?null:decisionTime();
        if(current!=null&&expired(current,acceptedAt))throw conflict(IamLifecycleException.Code.IAM_INVITATION_EXPIRED);
        int updated = jdbc.update("""
                UPDATE public.iam_org_membership
                SET status='ACTIVE',row_version=row_version+1
                WHERE organization_id=? AND user_id=? AND status='INVITED'
                """,organizationId,userId);
        if (updated != 1) throw new IllegalStateException("Concurrent invitation acceptance");
        if(current!=null && jdbc.update("""
            UPDATE public.iam_member_invitation SET status='ACCEPTED',decided_at=?,row_version=row_version+1
            WHERE invitation_id=? AND status='PENDING' AND row_version=?
            """,Timestamp.from(acceptedAt),current.invitationId(),current.rowVersion())!=1)
            throw new IamLifecycleException(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT,"Invitation version conflict");
        audit(tenantId,userId,userId,"MEMBER_JOINED");
        return new Member(userId,"MEMBER","ACTIVE");
    }

    private static IamLifecycleException conflict(IamLifecycleException.Code code){
        return new IamLifecycleException(code,code.name());
    }
    private void requireRecoveryClear(UUID tenant,UUID user){
        if(!recovery.underFence(tenant,user).clear()
           || jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",Long.class,tenant,user)!=0
           || jdbc.queryForObject("SELECT count(*) FROM public.iam_warehouse_staff_scope WHERE tenant_id=? AND actor_user_id=? AND state='ACTIVE'",Long.class,tenant,user)!=0)
            throw conflict(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED);
    }
    private record RehireReceipt(UUID target,long expected,UUID invitationId,long generation,Instant created){}
    private record RehireMember(String role,String status,long version){}
    /** Owner-authorized rehire/renewal; immutable receipt is bound to actor,
     * tenant, target and expected membership version. Never activates access. */
    @Transactional
    public Invitation rehire(VerifiedActor owner,UUID tenant,UUID user,long expectedVersion,UUID requestId){
        if(owner==null||tenant==null||user==null||requestId==null||expectedVersion<0)
            throw new IllegalArgumentException("IAM_REHIRE_ARGUMENTS");
        UUID actor=owner.userId();
        if(actor.equals(user))throw new SecurityException("IAM_REHIRE_SELF_DENIED");
        roleService.lockAndAuthorizeWithTarget(actor,tenant,user);
        owner.userId();
        assertEnforced(tenant);
        var receipt=jdbc.query("""
            SELECT target_user_id,expected_membership_version,invitation_id,generation,created_at
            FROM public.iam_rehire_receipt WHERE tenant_id=? AND actor_user_id=? AND request_id=?
            """,rs->rs.next()?new RehireReceipt(rs.getObject(1,UUID.class),rs.getLong(2),rs.getObject(3,UUID.class),
                rs.getLong(4),rs.getTimestamp(5).toInstant()):null,tenant,actor,requestId);
        if(receipt!=null){
            if(!receipt.target().equals(user)||receipt.expected()!=expectedVersion)
                throw conflict(IamLifecycleException.Code.IAM_IDEMPOTENCY_CONFLICT);
            return new Invitation(receipt.invitationId(),tenant,user,receipt.generation(),"PENDING",0,
                receipt.created(),null,receipt.created().plus(INVITATION_TTL));
        }
        String account=jdbc.query("""
            SELECT status FROM public.iam_user_account
            WHERE id=? AND principal_kind='HUMAN' AND ((external_subject IS NOT NULL AND length(trim(external_subject))>0)
                OR (external_subject IS NULL AND EXISTS(
                    SELECT 1 FROM public.iam_native_credential c JOIN public.iam_email_identity e ON e.current_owner_id=c.user_id
                    WHERE c.user_id=iam_user_account.id AND c.status='ACTIVE' AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL)))
            """,rs->rs.next()?rs.getString(1):null,user);
        if(!"ACTIVE".equals(account))throw new SecurityException("Employee account must be active");
        UUID org=organization(tenant);
        var member=jdbc.query("""
            SELECT role,status,row_version FROM public.iam_org_membership
            WHERE organization_id=? AND user_id=? FOR UPDATE
            """,rs->rs.next()?new RehireMember(rs.getString(1),rs.getString(2),rs.getLong(3)):null,org,user);
        if(member==null||"OWNER".equals(member.role()))throw new SecurityException("IAM_REHIRE_MEMBER_REQUIRED");
        if(member.version()!=expectedVersion)throw conflict(IamLifecycleException.Code.IAM_MEMBERSHIP_VERSION_CONFLICT);
        Invitation previous=latest(tenant,user);
        Instant now=decisionTime();
        boolean renewal="INVITED".equals(member.status())&&previous!=null&&expired(previous,now);
        if(!"LEFT".equals(member.status())&&!renewal)throw conflict(IamLifecycleException.Code.IAM_INVITATION_STATUS);
        requireRecoveryClear(tenant,user);
        // No previous row is possible on populated legacy LEFT. Reserve G1 so
        // the tenant-only compatibility accept can never activate this rehire.
        long generation=previous==null?2:Math.addExact(previous.generation(),1);
        if(previous!=null&&"PENDING".equals(previous.status())){
            if(!renewal)throw conflict(IamLifecycleException.Code.IAM_INVITATION_STATUS);
            if(jdbc.update("""
                UPDATE public.iam_member_invitation SET status='CANCELLED',decided_at=?,expired_at=?,row_version=row_version+1
                WHERE invitation_id=? AND status='PENDING' AND row_version=?
                """,Timestamp.from(now),Timestamp.from(now),previous.invitationId(),previous.rowVersion())!=1)
                throw conflict(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT);
        }
        if(jdbc.update("""
            UPDATE public.iam_org_membership SET role='MEMBER',status='INVITED',row_version=row_version+1
            WHERE organization_id=? AND user_id=? AND row_version=? AND status=?
            """,org,user,expectedVersion,member.status())!=1)
            throw conflict(IamLifecycleException.Code.IAM_MEMBERSHIP_VERSION_CONFLICT);
        Invitation issued=createInvitation(tenant,user,actor,generation,now);
        jdbc.update("""
            INSERT INTO public.iam_rehire_receipt
                (tenant_id,actor_user_id,request_id,target_user_id,expected_membership_version,invitation_id,generation,created_at)
            VALUES(?,?,?,?,?,?,?,?)
            """,tenant,actor,requestId,user,expectedVersion,issued.invitationId(),generation,Timestamp.from(issued.createdAt()));
        audit(tenant,actor,user,"MEMBER_INVITED");
        return issued;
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

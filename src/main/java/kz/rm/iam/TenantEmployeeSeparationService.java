package kz.rm.iam;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal separation primitive. No automatic rehire or domain-owned responsibility mutation. */
@Service
public class TenantEmployeeSeparationService {
    private final JdbcTemplate jdbc;
    private final TenantRoleService roles;
    public TenantEmployeeSeparationService(JdbcTemplate jdbc,TenantRoleService roles){
        this.jdbc=jdbc;this.roles=roles;
    }
    public record Receipt(UUID userId,long rowVersion,int revokedRoles,int revokedScopes){}
    private record Member(UUID organization,String role,String status,long version){}
    @Transactional
    public Receipt offboard(VerifiedActor owner,UUID tenant,UUID target,long expectedVersion){
        return separate(owner,tenant,target,expectedVersion,false);
    }
    @Transactional
    public Receipt cancelInvitation(VerifiedActor owner,UUID tenant,UUID target,long expectedVersion){
        return separate(owner,tenant,target,expectedVersion,true);
    }
    @Transactional
    public Receipt cancelVersioned(VerifiedActor owner,UUID tenant,UUID target,UUID invitationId,long generation,
                                   long invitationVersion,long membershipVersion){
        if(owner==null||tenant==null||target==null||invitationId==null||generation<1||invitationVersion<0||membershipVersion<0)
            throw new IllegalArgumentException("Invitation identity and versions required");
        roles.lockAndAuthorizeWithTarget(owner.userId(),tenant,target);
        boolean match=Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM public.iam_member_invitation
            WHERE tenant_id=? AND user_id=? AND invitation_id=? AND generation=?
              AND row_version=? AND status='PENDING'
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),
            tenant,target,invitationId,generation,invitationVersion));
        if(!match)throw new IamLifecycleException(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT,"Invitation version conflict");
        return separate(owner,tenant,target,membershipVersion,true);
    }
    private Receipt separate(VerifiedActor owner,UUID tenant,UUID target,long expectedVersion,boolean cancel){
        if(owner==null||tenant==null||target==null||owner.userId().equals(target))
            throw new SecurityException("IAM_SEPARATION_OWNER_REQUIRED");
        if(expectedVersion<0)throw new IllegalArgumentException("Expected membership version required");
        UUID actor=owner.userId();
        roles.lockAndAuthorizeWithTarget(actor,tenant,target);
        owner.userId();
        Member member=jdbc.query("""
            SELECT m.organization_id,m.role,m.status,m.row_version FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=? FOR UPDATE
            """,rs->rs.next()?new Member(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getLong(4)):null,tenant,target);
        if(member==null||"OWNER".equals(member.role()))throw new SecurityException("IAM_SEPARATION_MEMBER_REQUIRED");
        if(member.version()!=expectedVersion)throw new IamLifecycleException(IamLifecycleException.Code.IAM_MEMBERSHIP_VERSION_CONFLICT,"Membership version conflict");
        if(cancel?!"INVITED".equals(member.status()):!java.util.Set.of("ACTIVE","SUSPENDED").contains(member.status()))
            throw new IamLifecycleException(IamLifecycleException.Code.IAM_SEPARATION_STATUS,"Membership state conflict");
        Timestamp now=Timestamp.from(Instant.now());
        int removed=jdbc.update("DELETE FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",tenant,target);
        int scopes=jdbc.update("""
            UPDATE public.iam_warehouse_staff_scope SET state='REVOKED',changed_at=?,row_version=row_version+1
            WHERE tenant_id=? AND actor_user_id=? AND state='ACTIVE'
            """,now,tenant,target);
        int transfer=jdbc.update("""
            UPDATE public.iam_owner_transfer_request SET state='CANCELLED',decided_at=?,row_version=row_version+1
            WHERE tenant_id=? AND (to_user_id=? OR from_user_id=?) AND state='PENDING'
            """,now,tenant,target,target);
        if(transfer!=0)audit(tenant,actor,target,"OWNER_TRANSFER_CANCELLED",now);
        if(jdbc.update("""
            UPDATE public.iam_org_membership SET status='LEFT',row_version=row_version+1
            WHERE organization_id=? AND user_id=? AND row_version=? AND status=?
            """,member.organization(),target,expectedVersion,member.status())!=1)
            throw new IamLifecycleException(IamLifecycleException.Code.IAM_MEMBERSHIP_VERSION_CONFLICT,"Membership version conflict");
        if(cancel)jdbc.update("""
            UPDATE public.iam_member_invitation SET status='CANCELLED',decided_at=?,row_version=row_version+1
            WHERE tenant_id=? AND user_id=? AND status='PENDING'
            """,now,tenant,target);
        audit(tenant,actor,target,cancel?"MEMBER_INVITATION_CANCELLED":"MEMBER_OFFBOARDED",now);
        return new Receipt(target,Math.addExact(expectedVersion,1),removed,scopes);
    }
    private void audit(UUID tenant,UUID actor,UUID target,String action,Timestamp now){
        jdbc.update("""
            INSERT INTO public.iam_tenant_rbac_event
            (tenant_id,id,actor_user_id,action_code,target_user_id,occurred_at)
            VALUES(?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),actor,action,target,now);
    }
}

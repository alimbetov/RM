package kz.rm.iam;

import kz.rm.validation.RmValidationRules;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/** Tenant management metadata only. No global identity directory or profile secrets.
 * Admission and all reads share the existing account/workspace transaction fence.
 */
@Service
@Transactional
public class IamManagementQueryService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final MyAccessService access;
    private final kz.rm.files.AvatarProjection avatars;
    private final TenantMemberEnrollmentService enrollment;
    public IamManagementQueryService(JdbcTemplate jdbc,TenantAuthorization authorization,MyAccessService access,
            kz.rm.files.AvatarProjection avatars,TenantMemberEnrollmentService enrollment){
        this.jdbc=jdbc;this.authorization=authorization;this.access=access;this.avatars=avatars;this.enrollment=enrollment;
    }
    public enum MemberStatus { INVITED,ACTIVE,SUSPENDED,LEFT }
    public enum ScopeState { ACTIVE,REVOKED }
    public record Page<T>(List<T> items,int page,int size,long totalElements,long totalPages){}
    public record Member(UUID userId,String membershipRole,String status,Instant joinedAt,long rowVersion,kz.rm.files.AvatarReference avatar){
        public Member(UUID userId,String membershipRole,String status,Instant joinedAt,long rowVersion){
            this(userId,membershipRole,status,joinedAt,rowVersion,null);
        }
        Member withAvatar(kz.rm.files.AvatarReference picture){
            return new Member(userId,membershipRole,status,joinedAt,rowVersion,picture);
        }
    }
    public record MemberDetail(Member member,List<AssignedRole> roles,TenantMemberEnrollmentService.Invitation latestInvitation){}
    public record AssignedRole(UUID roleId,String code,String displayName,boolean active){}
    public record WarehouseScope(UUID warehouseId,UUID userId,String state,String warehouseStatus,
                                 UUID grantedBy,Instant grantedAt,Instant changedAt,long rowVersion){}
    public record Ownership(UUID requestId,UUID fromUserId,UUID toUserId,String state,
                            Instant requestedAt,Instant expiresAt,Instant decidedAt,long rowVersion,boolean expired){}
    public record AuditEvent(UUID id,UUID actorUserId,String actionCode,UUID targetUserId,
                             UUID roleId,String permissionCode,Instant occurredAt){}
    public record ManagementEvent(String source,UUID id,UUID actorUserId,String actionCode,
                                  UUID targetUserId,UUID entityId,UUID roleId,String permissionCode,Instant occurredAt){}
    public record MemberAccess(UUID userId,String membershipStatus,boolean eligible,
                               MyAccessService.EffectiveAccess effective){} 
    private static final String MEMBER_FROM="""
        FROM public.iam_org_membership m
        JOIN public.iam_workspace w ON w.organization_id=m.organization_id
        WHERE w.id=? AND w.kind='ORGANIZATION'
        """;
    private static final String MEMBER_COLUMNS="SELECT m.user_id,m.role,m.status,m.joined_at,m.row_version ";
    private static final RowMapper<Member> MEMBER_MAPPER=(rs,i)->new Member(rs.getObject(1,UUID.class),
            rs.getString(2),rs.getString(3),rs.getTimestamp(4).toInstant(),rs.getLong(5));

    private void owner(VerifiedActor actor,UUID tenant){
        if(actor==null)throw new SecurityException("Verified actor required");
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.TENANT_RBAC_MANAGE);
        actor.userId();
    }

    public Page<Member> members(VerifiedActor actor,UUID tenant,UUID userId,MemberStatus status,
                               OrganizationMembershipEntity.Role role,int page,int size){
        owner(actor,tenant);
        RmValidationRules.requirePage(page,size);
        String where=MEMBER_FROM;
        var args=new ArrayList<Object>();args.add(tenant);
        if(userId!=null){where+=" AND m.user_id=?";args.add(userId);}
        if(status!=null){where+=" AND m.status=?";args.add(status.name());}
        if(role!=null){where+=" AND m.role=?";args.add(role.name());}
        var base=paged(MEMBER_COLUMNS,where," ORDER BY m.user_id",args,MEMBER_MAPPER,page,size);
        var pictures=avatars.employees(actor,tenant,base.items().stream().map(Member::userId).toList());
        return new Page<>(base.items().stream().map(row->row.withAvatar(pictures.get(row.userId()))).toList(),
                base.page(),base.size(),base.totalElements(),base.totalPages());
    }
    public MemberDetail member(VerifiedActor actor,UUID tenant,UUID userId){
        owner(actor,tenant);
        var member=requireMember(tenant,userId);
        var roles=jdbc.query("""
            SELECT r.id,r.role_code,r.display_name,r.active
            FROM public.iam_tenant_user_role a
            JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
            WHERE a.tenant_id=? AND a.user_id=? ORDER BY r.role_code,r.id
            """,(rs,i)->new AssignedRole(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getBoolean(4)),tenant,userId);
        // Both membership and invitation CAS metadata are read under the existing owner fence.
        var invitation=enrollment.latestForManagement(tenant,userId);
        return new MemberDetail(member.withAvatar(avatars.employees(actor,tenant,List.of(userId)).get(userId)),
            List.copyOf(roles),invitation);
    }
    private Member requireMember(UUID tenant,UUID userId){
        return jdbc.query(MEMBER_COLUMNS+MEMBER_FROM+" AND m.user_id=?",MEMBER_MAPPER,tenant,userId)
                .stream().findFirst().orElseThrow(()->new IamManagementNotFoundException("IAM_MEMBER_NOT_FOUND"));
    }

    public Page<WarehouseScope> scopes(VerifiedActor actor,UUID tenant,UUID warehouse,UUID userId,
                                     ScopeState state,int page,int size){
        owner(actor,tenant);
        RmValidationRules.requirePage(page,size);
        if(userId!=null)requireMember(tenant,userId);
        if(warehouse!=null && !Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.org_location
                WHERE workspace_id=? AND id=? AND location_type='WAREHOUSE')
            """,Boolean.class,tenant,warehouse)))
            throw new IamManagementNotFoundException("IAM_WAREHOUSE_NOT_FOUND");
        String from="""
            FROM public.iam_warehouse_staff_scope s
            JOIN public.org_location l ON l.workspace_id=s.tenant_id AND l.id=s.warehouse_id
            WHERE s.tenant_id=?
            """;
        var args=new ArrayList<Object>();args.add(tenant);
        if(warehouse!=null){from+=" AND s.warehouse_id=?";args.add(warehouse);}
        if(userId!=null){from+=" AND s.actor_user_id=?";args.add(userId);}
        if(state!=null){from+=" AND s.state=?";args.add(state.name());}
        return paged("SELECT s.warehouse_id,s.actor_user_id,s.state,l.status,s.granted_by,s.granted_at,s.changed_at,s.row_version ",
                from," ORDER BY s.warehouse_id,s.actor_user_id",args,(rs,i)->new WarehouseScope(
                        rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),
                        rs.getObject(5,UUID.class),rs.getTimestamp(6).toInstant(),rs.getTimestamp(7).toInstant(),rs.getLong(8)),page,size);
    }

    /** Current owner or explicitly addressed active tenant member only.
     * Former owners are not granted administrative read merely by past participation.
     */
    public List<Ownership> ownership(VerifiedActor actor,UUID tenant,UUID requestId){
        if(actor==null||tenant==null)throw new SecurityException("Verified actor and tenant required");
        UUID user=actor.userId();
        authorization.lockActorAndTenant(user,tenant);
        actor.userId();
        String role=jdbc.query("""
            SELECT m.role FROM public.iam_workspace w
            JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
            JOIN public.iam_user_account u ON u.id=m.user_id
            WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
              AND m.user_id=? AND m.status='ACTIVE' AND u.status='ACTIVE'
            """,rs->rs.next()?rs.getString(1):null,tenant,user);
        if(role==null)throw new SecurityException("Active membership required");
        String sql="""
            SELECT request_id,from_user_id,to_user_id,state,requested_at,expires_at,decided_at,row_version
            FROM public.iam_owner_transfer_request WHERE tenant_id=?
            """;
        var args=new ArrayList<Object>();args.add(tenant);
        if(!"OWNER".equals(role)){sql+=" AND to_user_id=?";args.add(user);}
        if(requestId!=null){sql+=" AND request_id=?";args.add(requestId);}
        Instant now=Instant.now();
        return List.copyOf(jdbc.query(sql,(rs,i)->{
            var decided=rs.getTimestamp(7);var expiry=rs.getTimestamp(6).toInstant();
            String state=rs.getString(4);
            return new Ownership(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),state,rs.getTimestamp(5).toInstant(),expiry,
                    decided==null?null:decided.toInstant(),rs.getLong(8),"PENDING".equals(state)&&!expiry.isAfter(now));
        },args.toArray()));
    }

    public Page<AuditEvent> audit(VerifiedActor actor,UUID tenant,UUID targetUserId,String actionCode,int page,int size){
        owner(actor,tenant);
        RmValidationRules.requirePage(page,size);
        if(actionCode!=null&&!actionCode.matches("[A-Z][A-Z0-9_]{0,39}"))
            throw new IllegalArgumentException("Invalid audit action");
        String from="FROM public.iam_tenant_rbac_event WHERE tenant_id=?";
        var args=new ArrayList<Object>();args.add(tenant);
        if(targetUserId!=null){from+=" AND target_user_id=?";args.add(targetUserId);}
        if(actionCode!=null){from+=" AND action_code=?";args.add(actionCode);}
        return paged("SELECT id,actor_user_id,action_code,target_user_id,role_id,permission_code,occurred_at ",
                from," ORDER BY occurred_at DESC,id DESC",args,(rs,i)->new AuditEvent(
                        rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),
                        rs.getObject(4,UUID.class),rs.getObject(5,UUID.class),rs.getString(6),rs.getTimestamp(7).toInstant()),page,size);
    }

    public MemberAccess memberAccess(VerifiedActor actor,UUID tenant,UUID user){
        owner(actor,tenant);
        var member=requireMember(tenant,user);
        var effective=access.effectiveSnapshot(user,tenant);
        return new MemberAccess(user,member.status(),effective!=null,effective);
    }

    public Page<TenantRoleService.TenantRole> roles(VerifiedActor actor,UUID tenant,Boolean active,int page,int size){
        owner(actor,tenant);RmValidationRules.requirePage(page,size);
        String from="FROM public.iam_tenant_role WHERE tenant_id=?";
        var args=new ArrayList<Object>();args.add(tenant);
        if(active!=null){from+=" AND active=?";args.add(active);}
        return paged("SELECT id,role_code,display_name,active ",from," ORDER BY role_code,id",args,
                (rs,i)->new TenantRoleService.TenantRole(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getBoolean(4)),page,size);
    }
    public Page<TenantRoleService.RoleAssignment> assignments(VerifiedActor actor,UUID tenant,UUID user,UUID role,int page,int size){
        owner(actor,tenant);RmValidationRules.requirePage(page,size);
        String from="""
            FROM public.iam_tenant_user_role a JOIN public.iam_tenant_role r
              ON r.tenant_id=a.tenant_id AND r.id=a.role_id WHERE a.tenant_id=?
            """;
        var args=new ArrayList<Object>();args.add(tenant);
        if(user!=null){from+=" AND a.user_id=?";args.add(user);}
        if(role!=null){from+=" AND a.role_id=?";args.add(role);}
        return paged("SELECT a.user_id,a.role_id,r.role_code ",from," ORDER BY r.role_code,a.user_id,a.role_id",args,
                (rs,i)->new TenantRoleService.RoleAssignment(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3)),page,size);
    }
    public enum AuditSource { RBAC,WAREHOUSE,PERSONNEL }
    /** Preserve separate immutable sources, including historical warehouse events
     * that did not record target staff. Do not fabricate target identifiers. */
    public Page<ManagementEvent> managementAudit(VerifiedActor actor,UUID tenant,AuditSource source,
                                                  String action,int page,int size){
        owner(actor,tenant);RmValidationRules.requirePage(page,size);
        if(action!=null&&!action.matches("[A-Z][A-Z0-9_]{0,79}"))throw new IllegalArgumentException("Invalid audit action");
        String from="""
            FROM (
                SELECT 'RBAC' AS source,id,actor_user_id,action_code,target_user_id,
                       CAST(NULL AS UUID) AS entity_id,role_id,permission_code,occurred_at
                  FROM public.iam_tenant_rbac_event WHERE tenant_id=?
                UNION ALL
                SELECT 'WAREHOUSE',id,actor_user_id,action_code,CAST(NULL AS UUID),
                       entity_id,CAST(NULL AS UUID),CAST(NULL AS VARCHAR(90)),occurred_at
                  FROM crm.audit_event WHERE tenant_id=?
                    AND action_code IN ('WAREHOUSE_SCOPE_ASSIGNED','WAREHOUSE_SCOPE_REVOKED')
                UNION ALL
                SELECT 'PERSONNEL',id,actor_user_id,CONCAT('EMPLOYEE_',action_code),user_id,
                       CAST(NULL AS UUID),CAST(NULL AS UUID),CAST(NULL AS VARCHAR(90)),occurred_at
                  FROM iam_pii.tenant_employee_event WHERE tenant_id=?
            ) e WHERE 1=1
            """;
        var args=new ArrayList<Object>();args.add(tenant);args.add(tenant);args.add(tenant);
        if(source!=null){from+=" AND e.source=?";args.add(source.name());}
        if(action!=null){from+=" AND e.action_code=?";args.add(action);}
        return paged("SELECT source,id,actor_user_id,action_code,target_user_id,entity_id,role_id,permission_code,occurred_at ",
                from," ORDER BY occurred_at DESC,source,id DESC",args,(rs,i)->new ManagementEvent(
                    rs.getString(1),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),rs.getString(4),
                    rs.getObject(5,UUID.class),rs.getObject(6,UUID.class),rs.getObject(7,UUID.class),
                    rs.getString(8),rs.getTimestamp(9).toInstant()),page,size);
    }

    private <T> Page<T> paged(String select,String from,String order,List<Object> args,RowMapper<T> mapper,int page,int size){
        long total=jdbc.queryForObject("SELECT count(*) "+from,Long.class,args.toArray());
        long offset=(long)page*size;
        long pages=total/size+(total%size==0?0:1);
        if(offset>=total)return new Page<>(List.of(),page,size,total,pages);
        var bound=new ArrayList<Object>(args);bound.add(size);bound.add(offset);
        var items=jdbc.query(select+from+order+" LIMIT ? OFFSET ?",mapper,bound.toArray());
        return new Page<>(List.copyOf(items),page,size,total,pages);
    }
}

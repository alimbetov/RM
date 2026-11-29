package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Minimal post-login read model. One verified global identity may have unrelated
 * tenant memberships and global platform privileges. Never accepts caller userId.
 */
@Service
public class MyAccessService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;

    public MyAccessService(JdbcTemplate jdbc,TenantAuthorization authorization) {
        this.jdbc = jdbc;
        this.authorization = authorization;
    }

    public record Tenant(UUID tenantId, UUID organizationId,
                         String displayName, String membershipRole, boolean rbacEnforced) {}

    // Global lists are a single statement snapshot: distinguish an inactive
    // principal from a valid principal with no rows without a check/use gap.
    @Transactional(readOnly=true)
    public List<Tenant> myTenants(VerifiedActor actor) {
        UUID userId = actorId(actor);
        return jdbc.query("""
                SELECT t.tenant_id,t.organization_id,t.display_name,t.role,t.enforced
                FROM public.iam_user_account u
                LEFT JOIN (
                    SELECT m.user_id,w.id AS tenant_id,w.organization_id,o.display_name,m.role,
                           COALESCE(c.enforced,FALSE) AS enforced
                    FROM public.iam_org_membership m
                    JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                    JOIN public.org_organization o ON o.id=w.organization_id
                    LEFT JOIN public.iam_tenant_rbac_config c ON c.tenant_id=w.id
                    WHERE m.status='ACTIVE' AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                ) t ON t.user_id=u.id
                WHERE u.id=? AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
                ORDER BY t.display_name,t.tenant_id
                """,(org.springframework.jdbc.core.ResultSetExtractor<List<Tenant>>)rs->{
                    if(!rs.next())throw new SecurityException("Account inactive");
                    var result=new java.util.ArrayList<Tenant>();
                    do {
                        UUID tenant=rs.getObject(1,UUID.class);
                        if(tenant!=null)result.add(new Tenant(tenant,rs.getObject(2,UUID.class),
                                rs.getString(3),rs.getString(4),rs.getBoolean(5)));
                    }while(rs.next());
                    return List.copyOf(result);
                },userId);
    }

    @Transactional(readOnly=true)
    public List<String> myGlobalRoles(VerifiedActor actor) {
        UUID userId = actorId(actor);
        return jdbc.query("""
                SELECT a.role FROM public.iam_user_account u
                LEFT JOIN public.iam_global_role_assignment a ON a.user_id=u.id AND a.revoked_at IS NULL
                WHERE u.id=? AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
                ORDER BY a.role
                """,(org.springframework.jdbc.core.ResultSetExtractor<List<String>>)rs->{
                    if(!rs.next())throw new SecurityException("Account inactive");
                    var result=new java.util.ArrayList<String>();
                    do {
                        String role=rs.getString(1);
                        if(role!=null)result.add(role);
                    }while(rs.next());
                    return List.copyOf(result);
                },userId);
    }

    @Transactional // PostgreSQL row locks require a writable transaction
    public List<String> myFunctionalRoles(VerifiedActor actor,UUID tenantId) {
        UUID userId=actorId(actor);
        if(tenantId==null) throw new SecurityException("Tenant required");
        authorization.lockActorAndTenant(userId,tenantId);
        actor.userId();
        boolean hasMembership=jdbc.query("""
                SELECT 1
                FROM public.iam_workspace w
                JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
                WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                  AND m.user_id=? AND m.status='ACTIVE'
                  AND EXISTS(SELECT 1 FROM public.iam_user_account u
                             WHERE u.id=m.user_id AND u.principal_kind='HUMAN')
                """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),
                tenantId,userId);
        if(!hasMembership) throw new SecurityException("Active tenant membership required");
        return jdbc.query("""
                SELECT r.role_code FROM public.iam_tenant_user_role a
                JOIN public.iam_tenant_role r
                  ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                WHERE a.tenant_id=? AND a.user_id=? AND r.active=TRUE
                ORDER BY r.role_code
                """,(rs,n)->rs.getString(1),tenantId,userId);
    }

    private UUID actorId(VerifiedActor actor) {
        if(actor==null)throw new SecurityException("Verified principal required");
        return actor.userId();
    }
}

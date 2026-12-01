package kz.rm.iam;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

/** Owner-managed direct reporting lines. Membership/account generation changes
 * invalidate edges; explicit owner re-admission is required. No implicit RBAC grant. */
@Service
public class ReportingHierarchyService {
    private final JdbcTemplate jdbc;
    private final TenantRoleService roles;
    private final TenantAuthorization auth;
    public ReportingHierarchyService(JdbcTemplate jdbc,TenantRoleService roles,TenantAuthorization auth){
        this.jdbc=jdbc;this.roles=roles;this.auth=auth;
    }
    public record Line(UUID employeeId,UUID managerId,long rowVersion) {}
    private record Member(UUID organization,String role,long membershipVersion,long accountVersion) {}
    private Member activeMember(UUID tenant,UUID user){
        return jdbc.query("""
            SELECT m.organization_id,m.role,m.row_version,u.row_version
            FROM public.iam_workspace w JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
            JOIN public.iam_user_account u ON u.id=m.user_id
            WHERE w.id=? AND m.user_id=? AND m.status='ACTIVE' AND u.status='ACTIVE'
              AND u.principal_kind='HUMAN' AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
            """,rs->rs.next()?new Member(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getLong(4)):null,tenant,user);
    }
    private Line stored(UUID tenant,UUID employee){
        return jdbc.query("""
            SELECT manager_id,row_version FROM public.iam_reporting_line WHERE tenant_id=? AND employee_id=?
            """,rs->rs.next()?new Line(employee,rs.getObject(1,UUID.class),rs.getLong(2)):new Line(employee,null,0),tenant,employee);
    }
    @Transactional
    public Line get(VerifiedActor owner,UUID tenant,UUID employee){
        auth.requireForCommand(owner.userId(),tenant,DomainPermission.TENANT_RBAC_MANAGE);
        if(activeMember(tenant,employee)==null)throw new SecurityException("REPORTING_MEMBER_REQUIRED");
        return stored(tenant,employee);
    }
    /** Native callers must prelock employee and proposed manager in withActorAndAccounts. */
    @Transactional
    public Line setManager(VerifiedActor owner,UUID tenant,UUID employee,UUID manager,long expectedVersion){
        if(owner==null||tenant==null||employee==null||employee.equals(manager)||expectedVersion<0)
            throw new IllegalArgumentException("REPORTING_INVALID_INPUT");
        UUID actor=owner.userId();
        var accounts=new TreeSet<UUID>();accounts.add(actor);accounts.add(employee);
        if(manager!=null)accounts.add(manager);
        for(UUID id:accounts)auth.lockAccountsForWrite(id,id);
        roles.lockAndAuthorize(actor,tenant);
        Member e=activeMember(tenant,employee);
        Member m=manager==null?null:activeMember(tenant,manager);
        if(e==null||"OWNER".equals(e.role())||(manager!=null&&(m==null||
            !Set.of("OWNER","ADMIN","MANAGER").contains(m.role()))))
            throw new SecurityException("REPORTING_MEMBER_REQUIRED");
        Line old=stored(tenant,employee);
        if(old.rowVersion()!=expectedVersion)throw new IllegalStateException("REPORTING_VERSION_CONFLICT");
        if(manager==null&&old.managerId()==null)return old;
        // The exclusive workspace fence serializes all writers. Check even stale
        // edges, so later re-admission cannot unexpectedly close a cycle.
        var seen=new HashSet<UUID>();seen.add(employee);
        for(UUID cursor=manager;cursor!=null;cursor=stored(tenant,cursor).managerId()){
            if(!seen.add(cursor))throw new IllegalStateException("REPORTING_CYCLE");
        }
        long next=Math.addExact(expectedVersion,1);
        if(expectedVersion==0)jdbc.update("""
            INSERT INTO public.iam_reporting_line(tenant_id,organization_id,employee_id,manager_id,
                employee_membership_version,manager_membership_version,employee_account_version,manager_account_version,row_version)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,tenant,e.organization(),employee,manager,e.membershipVersion(),m==null?null:m.membershipVersion(),
            e.accountVersion(),m==null?null:m.accountVersion(),next);
        else if(jdbc.update("""
            UPDATE public.iam_reporting_line SET manager_id=?,employee_membership_version=?,manager_membership_version=?,
                employee_account_version=?,manager_account_version=?,row_version=?
            WHERE tenant_id=? AND employee_id=? AND row_version=?
            """,manager,e.membershipVersion(),m==null?null:m.membershipVersion(),e.accountVersion(),
            m==null?null:m.accountVersion(),next,tenant,employee,expectedVersion)!=1)
            throw new IllegalStateException("REPORTING_VERSION_CONFLICT");
        jdbc.update("""
            INSERT INTO public.iam_reporting_event(tenant_id,employee_id,row_version,actor_id,previous_manager_id,manager_id,occurred_at)
            VALUES(?,?,?,?,?,?,?)
            """,tenant,employee,next,actor,old.managerId(),manager,Timestamp.from(Instant.now()));
        owner.userId();
        return new Line(employee,manager,next);
    }
    /** Direct reports only. This is a transactional scope check, not a reusable grant.
     * A future calendar must apply the same live predicates in its SQL before LIMIT. */
    @Transactional(propagation=Propagation.MANDATORY)
    public boolean isDirectReport(VerifiedActor manager,UUID tenant,UUID employee){
        UUID actor=manager.userId();
        auth.requireForCommand(actor,tenant,DomainPermission.TASK_MANAGE);
        auth.requireTaskRead(actor,tenant);
        // No target lock after workspace admission. Current generation/status is
        // evaluated in this statement; future calendar reads must do so atomically.
        boolean permitted=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.iam_reporting_line r
              JOIN public.iam_org_membership e ON e.organization_id=r.organization_id AND e.user_id=r.employee_id
              JOIN public.iam_org_membership m ON m.organization_id=r.organization_id AND m.user_id=r.manager_id
              JOIN public.iam_user_account eu ON eu.id=e.user_id
              JOIN public.iam_user_account mu ON mu.id=m.user_id
              WHERE r.tenant_id=? AND r.employee_id=? AND r.manager_id=?
                AND e.status='ACTIVE' AND m.status='ACTIVE' AND e.role<>'OWNER'
                AND m.role IN ('OWNER','ADMIN','MANAGER')
                AND eu.status='ACTIVE' AND mu.status='ACTIVE'
                AND eu.principal_kind='HUMAN' AND mu.principal_kind='HUMAN'
                AND e.row_version=r.employee_membership_version AND m.row_version=r.manager_membership_version
                AND eu.row_version=r.employee_account_version AND mu.row_version=r.manager_account_version)
            """,Boolean.class,tenant,employee,actor));
        manager.userId();
        return permitted;
    }
}

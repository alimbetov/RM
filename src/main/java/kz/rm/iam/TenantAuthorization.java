package kz.rm.iam;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import java.util.UUID;

/**
 * Central authorization decision for implemented organization-domain operations.
 *
 * Actor ID is an INTERNAL trusted principal identifier, not a client-provided
 * claim. A future HTTP/queue adapter must authenticate the caller before use.
 * This class is not by itself an OIDC gateway or per-row PostgreSQL RLS.
 */
@Service
@RequiredArgsConstructor
public class TenantAuthorization {
    private final WorkspaceRepository workspaces;
    private final OrganizationMembershipRepository memberships;
    private final UserAccountRepository users;
    private final JdbcTemplate jdbc;
    private String commandTenantLockSql;
    private String commandActorLockSql;
    private boolean postgres;
    private record FreshMember(UUID organizationId, OrganizationMembershipEntity.Role role) {}

    @PostConstruct
    void initializeCommandLock() {
        String database=jdbc.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName());
        // PostgreSQL shared row locks let different employee commands run in parallel;
        // H2 uses its supported exclusive row lock for the test-only compatibility path.
        postgres=database!=null && database.toLowerCase(java.util.Locale.ROOT).contains("postgresql");
        String lockMode=postgres ? "FOR SHARE" : "FOR UPDATE";
        commandActorLockSql="SELECT status FROM public.iam_user_account WHERE id=? " + lockMode;
        commandTenantLockSql="SELECT id FROM public.iam_workspace WHERE id=? " + lockMode;
    }

    /**
     * Account FK writers must lock every participating account before workspace
     * admission. Use Java UUID order consistently with member restoration.
     * This is a lock primitive, not authorization; caller must still check
     * actor, tenant, target eligibility and object ownership in the same tx.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    void lockAccountsForWrite(UUID a,UUID b) {
        if(a==null||b==null)throw new SecurityException("Actor and target account required");
        UUID first=a.compareTo(b)<=0?a:b;
        UUID second=first.equals(a)?b:a;
        lockAccountRow(first);
        if(!first.equals(second))lockAccountRow(second);
    }

    /**
     * Account participants of a task command must be fenced in the same UUID
     * order before the workspace. Shared PostgreSQL locks fence suspension
     * without upgrading an already admitted account to an exclusive lock.
     * This primitive neither grants a permission nor admits a tenant.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public void fenceTaskAccounts(VerifiedActor actor,UUID recipient) {
        if(actor==null||recipient==null)throw new SecurityException("TASK_VERIFIED_PARTICIPANTS_REQUIRED");
        fenceActiveParticipants(actor,recipient,"TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
    }

    /** CRM responsible account must be fenced before workspace admission.
     * A null responsible account is legal for an unassigned interaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void fenceCrmResponsibilityAccounts(VerifiedActor actor,UUID responsible){
        if(actor==null)throw new SecurityException("Verified actor and tenant required");
        fenceActiveParticipants(actor,responsible,"Responsible must be active member of selected tenant");
    }

    /** Avatar operations fence both accounts BEFORE workspace admission.
     * Native transport must also supply the target to withActorAndAccounts.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public void fenceEmployeeAvatarAccounts(VerifiedActor actor,UUID employee){
        if(actor==null || employee==null)throw new SecurityException("Employee required");
        fenceActiveParticipants(actor,employee,"Employee unavailable");
    }

    /** IAM-owned policy; caller has already fenced actor and target accounts. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requireEmployeeAvatarAccess(UUID actor,UUID tenant,UUID employee,boolean modify){
        var admission=requireForCommand(actor,tenant,DomainPermission.FILES_READ);
        if(modify && !actor.equals(employee) && admission.role()!=OrganizationMembershipEntity.Role.OWNER)
            throw new SecurityException("Employee avatar modification denied");
        UUID member=jdbc.query("""
            SELECT user_id FROM public.iam_org_membership
            WHERE organization_id=? AND user_id=? AND status='ACTIVE' FOR UPDATE
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,admission.organizationId(),employee);
        String status=jdbc.query("""
            SELECT status FROM public.iam_user_account WHERE id=? AND principal_kind='HUMAN'
            """,rs->rs.next()?rs.getString(1):null,employee);
        if(member==null || !"ACTIVE".equals(status))throw new SecurityException("Employee unavailable");
    }

    private void fenceActiveParticipants(VerifiedActor actor,UUID recipient,String recipientDenial){
        UUID operator=actor.userId();
        var accounts=new java.util.TreeSet<UUID>();
        accounts.add(operator);
        if(recipient!=null)accounts.add(recipient);
        for(UUID id:accounts) {
            String status=jdbc.query(commandActorLockSql,rs->rs.next()?rs.getString(1):null,id);
            if(!"ACTIVE".equals(status)) {
                if(id.equals(operator))throw new SecurityException("Actor inactive or unknown");
                throw new SecurityException(recipientDenial);
            }
        }
        actor.userId();
    }

    /** Supervised handoff: fence accounts before the workspace; never grant permissions. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requirePickingAssignment(VerifiedActor supervisor,UUID tenant,UUID recipient) {
        requirePickingAssignment(supervisor,tenant,recipient,null);
    }

    /** Fence the previous picker too: assignment history writes its account FK.
     * The caller must revalidate the unfenced hint under the order lock. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requirePickingAssignment(VerifiedActor supervisor,UUID tenant,UUID recipient,UUID previousHint) {
        if(supervisor==null||recipient==null)throw new SecurityException("Actor and target account required");
        UUID actor=supervisor.userId();
        var accounts=new java.util.TreeSet<UUID>();
        accounts.add(actor);
        accounts.add(recipient);
        if(previousHint!=null)accounts.add(previousHint);
        accounts.forEach(this::lockAccountRow);
        requireForCommand(actor,tenant,DomainPermission.SALES_ORDER_CANCEL);
        requireForCommand(actor,tenant,DomainPermission.INVENTORY_RELEASE);
        requireForCommand(recipient,tenant,DomainPermission.SALES_ORDER_CONFIRM);
        requireForCommand(recipient,tenant,DomainPermission.INVENTORY_STOCK_READ);
        supervisor.userId();
    }

    /** Draft configuration only. Account FK locks precede workspace admission. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Decision requireEvtPolicyManage(VerifiedActor actor, UUID tenant, java.util.Set<UUID> recipients) {
        if(actor==null || tenant==null || recipients==null || recipients.size()>100)
            throw new SecurityException("EVT_POLICY_DENIED");
        UUID operator=actor.userId();
        require(operator,tenant,DomainPermission.EVT_POLICY_MANAGE);
        var accounts=new java.util.TreeSet<UUID>(recipients);
        accounts.add(operator);
        accounts.forEach(this::lockAccountRow);
        Decision permit=requireForCommand(operator,tenant,DomainPermission.EVT_POLICY_MANAGE);
        for(UUID recipient:recipients) {
            Boolean active=jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.iam_user_account u
                  JOIN public.iam_org_membership m ON m.user_id=u.id
                  JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                  WHERE u.id=? AND w.id=? AND u.status='ACTIVE'
                    AND u.principal_kind='HUMAN' AND m.status='ACTIVE')
                """,Boolean.class,recipient,tenant);
            if(!Boolean.TRUE.equals(active))throw new SecurityException("EVT_POLICY_AUDIENCE_DENIED");
        }
        actor.userId();
        return permit;
    }

    private void lockAccountRow(UUID id) {
        jdbc.query("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",
                (org.springframework.jdbc.core.ResultSetExtractor<Boolean>) rs->rs.next(),id);
    }

    /**
     * Unforgeable inside application Java code: only TenantAuthorization can
     * create a permission decision. It is not an authentication credential.
     */
    public static final class Decision {
        private final UUID actorId,tenantId,organizationId;
        private final OrganizationMembershipEntity.Role role;
        private final DomainPermission permission;
        private final TransactionSynchronization admissionMarker;
        private Decision(UUID actorId,UUID tenantId,UUID organizationId,
                         OrganizationMembershipEntity.Role role,DomainPermission permission,
                         TransactionSynchronization admissionMarker) {
            this.actorId=actorId;this.tenantId=tenantId;this.organizationId=organizationId;
            this.role=role;this.permission=permission;this.admissionMarker=admissionMarker;
        }
        public UUID actorId(){return actorId;}
        public UUID tenantId(){return tenantId;}
        public UUID organizationId(){return organizationId;}
        public OrganizationMembershipEntity.Role role(){return role;}
        public DomainPermission permission(){return permission;}
        /** A command permit cannot be replayed in another transaction. */
        public boolean validForCurrentTransaction() {
            return admissionMarker!=null
                    && TransactionSynchronizationManager.isActualTransactionActive()
                    && TransactionSynchronizationManager.isSynchronizationActive()
                    && TransactionSynchronizationManager.getSynchronizations().contains(admissionMarker);
        }
    }

    /** Conservative preview snapshot, not an account generation or reusable permit.
     * Re-read after current Native and explicit CATALOG grants under owner fences. */
    public record ProductPreviewFence(UUID membershipId,long membershipVersion,long accountVersion) {}
    @Transactional(propagation=Propagation.MANDATORY)
    public ProductPreviewFence productPreviewFence(VerifiedActor actor,UUID tenant){
        if(actor==null||!actor.isNativeSession())throw new SecurityException("Native admission required");
        UUID user=actor.userId();
        requireForCommand(user,tenant,DomainPermission.CATALOG_READ);
        requireForCommand(user,tenant,DomainPermission.CATALOG_WRITE);
        var result=jdbc.query("""
            SELECT m.id,m.row_version,u.row_version
            FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            JOIN public.iam_user_account u ON u.id=m.user_id
            WHERE w.id=? AND w.status='ACTIVE' AND m.user_id=? AND m.status='ACTIVE'
              AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
            """,rs->rs.next()?new ProductPreviewFence(rs.getObject(1,UUID.class),rs.getLong(2),rs.getLong(3)):null,tenant,user);
        if(result==null)throw new SecurityException("Preview lifecycle unavailable");
        actor.userId();
        return result;
    }

    /**
     * Only for mutating domain transactions. The shared workspace lock is kept
     * until COMMIT, so an OWNER revocation (workspace FOR UPDATE) cannot cross
     * an already-authorized mutation. Authentication / membership state changes
     * must follow the same lock protocol in their own admin workflows.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public Decision requireForCommand(UUID actorId,UUID tenantId,DomainPermission permission) {
        if(actorId==null || tenantId==null || permission==null)
            throw new SecurityException("Authenticated actor, tenant and permission required");
        lockActorAndTenant(actorId,tenantId);

        // A JPA persistence context may already contain an ACTIVE membership or
        // workspace loaded before another transaction suspended it. The tenant
        // lock serializes trusted status writers; re-read current DB status
        // after admission, and fail closed if JPA returns a stale role.
        FreshMember fresh=jdbc.query("""
                SELECT w.organization_id,m.role
                FROM public.iam_workspace w
                JOIN public.iam_org_membership m
                  ON m.organization_id=w.organization_id AND m.user_id=?
                WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                  AND m.status='ACTIVE'
                """,rs->rs.next()
                ?new FreshMember(rs.getObject(1,UUID.class),
                    OrganizationMembershipEntity.Role.valueOf(rs.getString(2))):null,
                actorId,tenantId);
        if(fresh==null) throw new SecurityException("Active organization membership required");
        Decision checked=require(actorId,tenantId,permission);
        if(!fresh.organizationId().equals(checked.organizationId()) ||
                fresh.role()!=checked.role())
            throw new SecurityException("Stale membership decision");
        if(!TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("Transactional synchronization required");
        TransactionSynchronization marker=new TransactionSynchronization() {};
        TransactionSynchronizationManager.registerSynchronization(marker);
        return new Decision(checked.actorId(),checked.tenantId(),
                checked.organizationId(),checked.role(),checked.permission(),marker);
    }

    // Package-private fence for IAM metadata reads, not a permission decision.
    @Transactional(propagation=Propagation.MANDATORY)
    void lockActorAndTenant(UUID actorId,UUID tenantId) {
        // A global account status UPDATE conflicts with this row lock, so an
        // account suspension cannot commit across an admitted business command.
        // Lock actor first, tenant second; future status writers must obey the
        // same lock order and tenant membership writers must fence on workspace.
        String actorStatus=jdbc.query(commandActorLockSql,rs->
                rs.next()?rs.getString(1):null,actorId);
        if(!"ACTIVE".equals(actorStatus))
            throw new SecurityException("Actor inactive or unknown");
        UUID locked=jdbc.query(commandTenantLockSql,rs->
                rs.next()?rs.getObject(1,UUID.class):null,tenantId);
        if(locked==null || !locked.equals(tenantId))
            throw new SecurityException("Tenant unavailable");
    }

    /**
     * Read-only TASK admission for SQL projections. Same current account and
     * workspace fences (in the same order) as command admission. Read only
     * fresh JDBC state after the fence; no JPA entity materialization, cache,
     * reusable Decision, or permission for mutation. Keep this API specific
     * to TASK_READ until additional read domains are independently qualified.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public void requireTaskRead(UUID actorId,UUID tenantId) {
        if(actorId==null||tenantId==null)
            throw new SecurityException("Authenticated actor and tenant required");
        if(!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("Transactional synchronization required");
        lockTaskActorAndTenant(actorId,tenantId);
        requireFreshTaskRead(actorId,tenantId);
    }

    // Shared task-only fence. The fresh grant statement must execute AFTER
    // these locks, including when a lock has waited for a status writer.
    private void lockTaskActorAndTenant(UUID actorId,UUID tenantId){
        if(postgres) {
            // A materialized actor CTE supplies an ACTIVE row before the
            // outer LockRows node locks a workspace. Both FOR SHARE locks
            // remain through COMMIT. Preserve actor-before-tenant order.
            // Do NOT include RBAC or membership here: if the workspace
            // lock waits for a revocation, the initial statement snapshot
            // can predate it. The next statement is fresh at READ COMMITTED.
            UUID locked=jdbc.query("""
                    SELECT w.id
                    FROM (WITH actor_fence AS MATERIALIZED (
                        SELECT id,status FROM public.iam_user_account
                        WHERE id=? FOR SHARE
                    )
                    SELECT workspace.id
                    FROM actor_fence a
                    JOIN public.iam_workspace workspace ON workspace.id=?
                    WHERE a.status='ACTIVE'
                    FOR SHARE OF workspace) w
                    """,rs->rs.next()?rs.getObject(1,UUID.class):null,actorId,tenantId);
            if(!tenantId.equals(locked)) {
                // The combined fence returned no admitted pair. Preserve
                // the established denial classification on this failure-only
                // path; never turn a failed fence into successful admission.
                String actorStatus=jdbc.query(commandActorLockSql,rs->
                    rs.next()?rs.getString(1):null,actorId);
                if(!"ACTIVE".equals(actorStatus))
                    throw new SecurityException("Actor inactive or unknown");
                throw new SecurityException("Tenant unavailable");
            }
        } else {
            lockActorAndTenant(actorId,tenantId);
        }
    }

    private record TaskManagementGrants(UUID organizationId,OrganizationMembershipEntity.Role role,
                                        boolean enforced,boolean manage,boolean read) {}

    /**
     * Task management admission only. Consolidate the two fresh grant checks
     * and membership lookup after the same account/workspace locks.
     * Keep the existing JPA stale-state checks as an independent fail-closed
     * guard; this is not a cache or a reusable permission decision.
     */
    @Transactional(propagation=Propagation.MANDATORY)
    OrganizationMembershipEntity.Role requireTaskManagementScope(UUID actorId,UUID tenantId){
        if(!postgres){
            var permit=requireForCommand(actorId,tenantId,DomainPermission.TASK_MANAGE);
            requireTaskReadAfterManagement(permit);
            return permit.role();
        }
        if(actorId==null||tenantId==null)throw new SecurityException("Authenticated actor and tenant required");
        if(!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("Transactional synchronization required");
        lockTaskActorAndTenant(actorId,tenantId);
        TaskManagementGrants grants=jdbc.query("""
            SELECT w.organization_id,m.role,
                   COALESCE(cfg.enforced,FALSE) AS enforced,
                   COALESCE(g.can_manage,FALSE) AS can_manage,
                   COALESCE(g.can_read,FALSE) AS can_read
            FROM public.iam_workspace w
            JOIN public.iam_org_membership m
              ON m.organization_id=w.organization_id AND m.user_id=?
            LEFT JOIN public.iam_tenant_rbac_config cfg ON cfg.tenant_id=w.id
            CROSS JOIN LATERAL (
                SELECT bool_or(p.permission_code='TASK_MANAGE') AS can_manage,
                       bool_or(p.permission_code='TASK_READ') AS can_read
                FROM public.iam_tenant_user_role a
                JOIN LATERAL (
                    SELECT r.id FROM public.iam_tenant_role r
                    WHERE r.tenant_id=a.tenant_id AND r.id=a.role_id AND r.active=TRUE
                    OFFSET 0
                ) r ON TRUE
                JOIN LATERAL (
                    SELECT p.permission_code FROM public.iam_tenant_role_permission p
                    WHERE p.tenant_id=a.tenant_id AND p.role_id=r.id
                      AND p.permission_code IN ('TASK_MANAGE','TASK_READ')
                    OFFSET 0
                ) p ON TRUE
                WHERE a.tenant_id=w.id AND a.user_id=m.user_id
            ) g
            WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
              AND m.status='ACTIVE'
              AND EXISTS(SELECT 1 FROM public.iam_user_account u
                         WHERE u.id=m.user_id AND u.principal_kind='HUMAN')
            """,rs->rs.next()?new TaskManagementGrants(rs.getObject(1,UUID.class),
                OrganizationMembershipEntity.Role.valueOf(rs.getString(2)),
                rs.getBoolean(3),rs.getBoolean(4),rs.getBoolean(5)):null,actorId,tenantId);
        if(grants==null)throw new SecurityException("Active organization membership required");
        var checked=require(actorId,tenantId,DomainPermission.TASK_MANAGE,
            new TaskGrantAdmission(grants.role(),grants.enforced(),grants.manage()));
        if(!grants.organizationId().equals(checked.organizationId())||grants.role()!=checked.role())
            throw new SecurityException("Stale membership decision");
        if(grants.enforced()?!grants.read():!permitted(DomainPermission.TASK_READ,grants.role()))
            throw new SecurityException("Tenant RBAC permission denied");
        return checked.role();
    }

    // A command permit has already acquired the same account and workspace
    // locks in this transaction. Keep the fresh READ grant check; do not
    // reacquire shared row locks or reuse a permission from the command.
    @Transactional(propagation=Propagation.MANDATORY)
    void requireTaskReadAfterManagement(Decision permit){
        if(permit==null||permit.permission()!=DomainPermission.TASK_MANAGE
                ||!permit.validForCurrentTransaction())
            throw new SecurityException("TASK_MANAGEMENT_ADMISSION_REQUIRED");
        requireFreshTaskRead(permit.actorId(),permit.tenantId());
    }

    private record TaskGrantAdmission(OrganizationMembershipEntity.Role role,boolean enforced,boolean granted) {}

    private void requireFreshTaskRead(UUID actorId,UUID tenantId){
        TaskGrantAdmission admission=queryTaskGrant(actorId,tenantId,DomainPermission.TASK_READ);
        if(admission==null)
            throw new SecurityException("Active organization membership required");
        if(admission.enforced() ? !admission.granted()
                : !permitted(DomainPermission.TASK_READ,admission.role()))
            throw new SecurityException("Tenant RBAC permission denied");
    }

    private TaskGrantAdmission queryTaskGrant(UUID actorId,UUID tenantId,DomainPermission permission){
        if(permission!=DomainPermission.TASK_READ&&permission!=DomainPermission.TASK_MANAGE)
            throw new IllegalArgumentException("TASK_GRANT_SCOPE_REQUIRED");
        // Bind the actor and tenant before joining grants. PostgreSQL must
        // not build a broad permission-side hash/scan for a single actor.
        // The caller's account/workspace fences and fresh statement snapshot
        // are unchanged. No cached grants or cross-transaction decisions.
        // Keep an explicit outer SELECT for the existing read-only JDBC
        // admission/probe contract. The nested CTEs contain only SELECTs.
        String sql=postgres?"""
                SELECT admitted.role,admitted.enforced,admitted.granted
                FROM (WITH scope AS MATERIALIZED (
                    SELECT CAST(? AS VARCHAR) AS permission_code,
                           CAST(? AS UUID) AS user_id,CAST(? AS UUID) AS tenant_id
                ), actor_roles AS MATERIALIZED (
                    SELECT a.tenant_id,a.role_id
                    FROM public.iam_tenant_user_role a
                    WHERE a.tenant_id=(SELECT tenant_id FROM scope)
                      AND a.user_id=(SELECT user_id FROM scope)
                )
                SELECT m.role,
                       COALESCE((SELECT cfg.enforced FROM public.iam_tenant_rbac_config cfg
                                 WHERE cfg.tenant_id=w.id),FALSE) AS enforced,
                       EXISTS(SELECT 1 FROM actor_roles a
                              JOIN LATERAL (
                                  SELECT r.id FROM public.iam_tenant_role r
                                  WHERE r.tenant_id=a.tenant_id AND r.id=a.role_id AND r.active=TRUE
                                  OFFSET 0
                              ) r ON TRUE
                              JOIN LATERAL (
                                  SELECT p.role_id FROM public.iam_tenant_role_permission p
                                  WHERE p.tenant_id=a.tenant_id AND p.role_id=r.id
                                    AND p.permission_code=(SELECT permission_code FROM scope)
                                  OFFSET 0
                              ) p ON TRUE) AS granted
                FROM scope b JOIN public.iam_workspace w ON w.id=b.tenant_id
                JOIN public.iam_org_membership m
                  ON m.organization_id=w.organization_id AND m.user_id=b.user_id
                WHERE w.kind='ORGANIZATION' AND w.status='ACTIVE'
                  AND m.status='ACTIVE'
                  AND EXISTS(SELECT 1 FROM public.iam_user_account u WHERE u.id=m.user_id AND u.principal_kind='HUMAN')
                ) admitted
                """:"""
                SELECT m.role,
                       COALESCE((SELECT cfg.enforced FROM public.iam_tenant_rbac_config cfg
                                 WHERE cfg.tenant_id=w.id),FALSE) AS enforced,
                       EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                              JOIN public.iam_tenant_role r
                                ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                              JOIN public.iam_tenant_role_permission p
                                ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                              WHERE a.tenant_id=w.id AND a.user_id=m.user_id
                                AND r.active=TRUE AND p.permission_code=?) AS granted
                FROM public.iam_workspace w
                JOIN public.iam_org_membership m
                  ON m.organization_id=w.organization_id AND m.user_id=?
                WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                  AND m.status='ACTIVE'
                  AND EXISTS(SELECT 1 FROM public.iam_user_account u WHERE u.id=m.user_id AND u.principal_kind='HUMAN')
                """;
        return jdbc.query(sql,rs->rs.next()?new TaskGrantAdmission(
                    OrganizationMembershipEntity.Role.valueOf(rs.getString(1)),
                    rs.getBoolean(2),rs.getBoolean(3)):null,
                permission.name(),actorId,tenantId);
    }

    public Decision require(UUID actorId, UUID tenantId, DomainPermission permission) {
        return require(actorId,tenantId,permission,null);
    }

    private Decision require(UUID actorId,UUID tenantId,DomainPermission permission,TaskGrantAdmission freshTaskGrant) {
        if (actorId == null || tenantId == null || permission == null)
            throw new SecurityException("Authenticated actor, tenant and permission required");
        if (permission==DomainPermission.EVT_WORKER_DISCOVER)
            throw new SecurityException("EVT_WORKER_SERVICE_PRINCIPAL_REQUIRED");
        var actor = users.findById(actorId)
            .orElseThrow(() -> new SecurityException("Actor unknown"));
        if (actor.getPrincipalKind()!=UserAccountEntity.PrincipalKind.HUMAN)
            throw new SecurityException("Human principal required");
        if (actor.getStatus() != UserAccountEntity.Status.ACTIVE)
            throw new SecurityException("Actor inactive");
        var workspace = workspaces.findById(tenantId)
            .orElseThrow(() -> new SecurityException("Tenant unknown"));
        if (workspace.getKind() != WorkspaceEntity.Kind.ORGANIZATION
                || workspace.getStatus() != WorkspaceEntity.Status.ACTIVE
                || workspace.getOrganizationId() == null)
            throw new SecurityException("Organization tenant must be active");
        var membership = memberships.findByOrganizationIdAndUserId(
                workspace.getOrganizationId(),actorId)
            .orElseThrow(() -> new SecurityException("Active membership required"));
        if (membership.getStatus() != OrganizationMembershipEntity.Status.ACTIVE)
            throw new SecurityException("Inactive membership");
        if (permission==DomainPermission.TENANT_RBAC_MANAGE) {
            // Membership ownership is a separately anchored, non-delegable admin
            // capability; functional RBAC cannot grant RBAC_MANAGE to itself.
            if (membership.getRole()!=OrganizationMembershipEntity.Role.OWNER)
                throw new SecurityException("Only organization owner can manage tenant RBAC");
        } else if (postgres && permission==DomainPermission.TASK_MANAGE) {
            // Reuse the bounded actor/tenant role lookup already used for
            // TASK_READ. Keep JPA actor/workspace/membership checks above
            // and requireForCommand's separate fresh-member and lock checks.
            // No cached permissions, no grant from membership alone under RBAC.
            TaskGrantAdmission admission=freshTaskGrant!=null?freshTaskGrant:queryTaskGrant(actorId,tenantId,permission);
            if(admission==null)
                throw new SecurityException("Active organization membership required");
            if(admission.role()!=membership.getRole())
                throw new SecurityException("Stale membership decision");
            if(admission.enforced()){
                if(!admission.granted())throw new SecurityException("Tenant RBAC permission denied");
            }else if(!permitted(permission,membership.getRole())){
                throw new SecurityException("Domain permission denied");
            }
        } else {
            boolean enforced=Boolean.TRUE.equals(jdbc.query("""
                SELECT enforced FROM public.iam_tenant_rbac_config WHERE tenant_id=?
                """,rs->rs.next() && rs.getBoolean(1),tenantId));
            if (enforced) {
                Integer grants=jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_tenant_user_role a
                    JOIN public.iam_tenant_role r
                      ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                    JOIN public.iam_tenant_role_permission p
                      ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                    WHERE a.tenant_id=? AND a.user_id=? AND r.active=TRUE AND p.permission_code=?
                    """,Integer.class,tenantId,actorId,permission.name());
                if(grants==null || grants==0)
                    throw new SecurityException("Tenant RBAC permission denied");
            } else if (!permitted(permission,membership.getRole())) {
                throw new SecurityException("Domain permission denied");
            }
        }
        return new Decision(actorId,tenantId,workspace.getOrganizationId(),membership.getRole(),permission,null);
    }

    /** Narrow service-only admission. Reuse the actor -> workspace lock protocol,
     * fresh DB membership and effective role grants, not a synthetic VerifiedActor. */
    public static final class IntradayReadPermit {
        private final UUID tenant;
        private final VerifiedServiceActor actor;
        private final TransactionSynchronization marker;
        private IntradayReadPermit(UUID tenant,VerifiedServiceActor actor,TransactionSynchronization marker){
            this.tenant=tenant;this.actor=actor;this.marker=marker;
        }
        public void assertCurrent(UUID expectedTenant){
            actor.accountId();
            if(!tenant.equals(expectedTenant)||!TransactionSynchronizationManager.isActualTransactionActive()
               ||!TransactionSynchronizationManager.isSynchronizationActive()
               ||!TransactionSynchronizationManager.getSynchronizations().contains(marker))
                throw new SecurityException("INT_INTRADAY_PERMIT_REQUIRED");
        }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public IntradayReadPermit requireIntradayRead(VerifiedServiceActor actor,UUID tenantId) {
        actor.requirePurpose(VerifiedServiceActor.Purpose.INT_INTRADAY);
        UUID id=actor.accountId();
        lockActorAndTenant(id,tenantId);
        var org=jdbc.query("""
            SELECT o.id FROM public.org_organization o JOIN public.iam_workspace w ON w.organization_id=o.id
            WHERE w.id=? AND o.status='ACTIVE' FOR SHARE OF o NOWAIT
            """,(rs,n)->rs.getObject(1,UUID.class),tenantId);
        if(org.isEmpty())throw new SecurityException("INT_INTRADAY_ORG_DENIED");
        boolean allowed=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(
              SELECT 1 FROM public.iam_user_account u
              JOIN public.iam_workspace w ON w.id=?
              JOIN public.iam_org_membership m ON m.organization_id=w.organization_id AND m.user_id=u.id
              JOIN public.iam_tenant_rbac_config cfg ON cfg.tenant_id=w.id
              WHERE u.id=? AND u.external_subject=? AND u.status='ACTIVE' AND u.principal_kind='SERVICE'
                AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                AND m.role='MEMBER' AND m.status='ACTIVE' AND cfg.enforced
                AND EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                    JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                    JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                    WHERE a.tenant_id=w.id AND a.user_id=u.id AND r.active AND p.permission_code='SALES_ORDER_READ')
                AND NOT EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                    JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                    JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                    WHERE a.tenant_id=w.id AND a.user_id=u.id AND r.active AND p.permission_code<>'SALES_ORDER_READ'))
            """,Boolean.class,tenantId,id,actor.subject()));
        if(!allowed)throw new SecurityException("INT_SERVICE_SCOPE_DENIED");
        actor.accountId();
        TransactionSynchronization marker=new TransactionSynchronization(){};
        TransactionSynchronizationManager.registerSynchronization(marker);
        return new IntradayReadPermit(tenantId,actor,marker);
    }

    /** Narrow discovery permit, not notification delivery or user impersonation. */
    public static final class EvtWorkerPermit {
        private final UUID tenant;
        private final VerifiedServiceActor actor;
        private final TransactionSynchronization marker;
        private EvtWorkerPermit(UUID tenant,VerifiedServiceActor actor,TransactionSynchronization marker){
            this.tenant=tenant;this.actor=actor;this.marker=marker;
        }
        public void assertCurrent(UUID expectedTenant){
            actor.requirePurpose(VerifiedServiceActor.Purpose.EVT_DISCOVERY);
            if(!tenant.equals(expectedTenant)||!TransactionSynchronizationManager.isActualTransactionActive()
               ||!TransactionSynchronizationManager.isSynchronizationActive()
               ||!TransactionSynchronizationManager.getSynchronizations().contains(marker))
                throw new SecurityException("EVT_WORKER_PERMIT_REQUIRED");
        }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public EvtWorkerPermit requireEvtWorkerDiscovery(VerifiedServiceActor actor,UUID tenant){
        if(actor==null||tenant==null||!postgres)throw new SecurityException("EVT_WORKER_SCOPE_DENIED");
        actor.requirePurpose(VerifiedServiceActor.Purpose.EVT_DISCOVERY);
        UUID id=actor.accountId();
        lockActorAndTenant(id,tenant);
        Boolean bound=jdbc.query("""
            SELECT enabled FROM public.iam_evt_worker_scope WHERE account_id=? AND tenant_id=? FOR SHARE
            """,rs->rs.next()&&rs.getBoolean(1),id,tenant);
        if(!Boolean.TRUE.equals(bound))throw new SecurityException("EVT_WORKER_SCOPE_DENIED");
        if(jdbc.query("""
            SELECT o.id FROM public.org_organization o JOIN public.iam_workspace w ON w.organization_id=o.id
            WHERE w.id=? AND o.status='ACTIVE' FOR SHARE OF o NOWAIT
            """,(rs,n)->rs.getObject(1,UUID.class),tenant).isEmpty())
            throw new SecurityException("EVT_WORKER_ORG_DENIED");
        boolean allowed=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(
              SELECT 1 FROM public.iam_user_account u
              JOIN public.iam_workspace w ON w.id=?
              JOIN public.iam_org_membership m ON m.organization_id=w.organization_id AND m.user_id=u.id
              JOIN public.iam_tenant_rbac_config cfg ON cfg.tenant_id=w.id
              WHERE u.id=? AND u.external_subject=? AND u.status='ACTIVE' AND u.principal_kind='SERVICE'
                AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                AND m.role='MEMBER' AND m.status='ACTIVE' AND cfg.enforced
                AND NOT EXISTS(SELECT 1 FROM public.iam_global_role_assignment g
                    WHERE g.user_id=u.id AND g.revoked_at IS NULL)
                AND EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                    JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                    JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                    WHERE a.tenant_id=w.id AND a.user_id=u.id AND r.active AND p.permission_code='EVT_WORKER_DISCOVER')
                AND NOT EXISTS(SELECT 1 FROM public.iam_tenant_user_role a
                    JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
                    JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
                    WHERE a.tenant_id=w.id AND a.user_id=u.id AND r.active AND p.permission_code<>'EVT_WORKER_DISCOVER'))
            """,Boolean.class,tenant,id,actor.subject()));
        if(!allowed)throw new SecurityException("EVT_WORKER_SCOPE_DENIED");
        actor.accountId();
        var marker=new TransactionSynchronization(){};
        TransactionSynchronizationManager.registerSynchronization(marker);
        return new EvtWorkerPermit(tenant,actor,marker);
    }

    // Package-private for the self-access read model; same legacy policy as command admission.
    boolean permitted(DomainPermission permission, OrganizationMembershipEntity.Role role) {
        if (role == null) return false;
        return switch (permission) {
            case CRM_READ, ORGANIZATION_LOCATION_READ, INVENTORY_STOCK_READ, SALES_ORDER_READ, TASK_READ -> true;
            case TENANT_RBAC_MANAGE, SALES_PROPOSAL_RESPOND, SALES_ORDER_CREATE, SALES_ORDER_CONFIRM, SALES_ORDER_CANCEL,
                 SALES_ORDER_FULFILL, SALES_RETURN_REVIEW, SALES_RETURN_RECEIVE,
                 SALES_RETURN_INSPECT, SALES_RETURN_POST, SALES_PACKAGING_MANAGE, INVENTORY_RELEASE,
                 INVENTORY_RECEIVE, INVENTORY_ADJUST, INVENTORY_RESERVE,
                 INVENTORY_FULFILL, FILES_UPLOAD, FILES_READ, FILES_ATTACH,
                 FILES_DETACH, FILES_DELETE, CATALOG_READ, CATALOG_WRITE,
                 CATALOG_PRICE_MANAGE, CATALOG_PUBLISH,
                 STOREFRONT_OFFER_MANAGE, STOREFRONT_OFFER_PUBLISH, TASK_MANAGE, TASK_EXECUTE,
                 REPORT_READ, REPORT_GENERATE, REPORT_AUDIENCE_MANAGE, REPORT_RETENTION_MANAGE,
                 EVT_PREVIEW, EVT_POLICY_MANAGE, EVT_SIMULATE, EVT_INAPP_QUALIFY, EVT_INBOX_READ, EVT_WORKER_DISCOVER, EVT_OBSERVE -> false;
            case CRM_PII_READ -> role == OrganizationMembershipEntity.Role.OWNER
                || role == OrganizationMembershipEntity.Role.ADMIN
                || role == OrganizationMembershipEntity.Role.MANAGER;
            case CRM_WRITE, ORGANIZATION_LOCATION_WRITE, INVENTORY_SETTINGS_MANAGE ->
                role == OrganizationMembershipEntity.Role.OWNER
                || role == OrganizationMembershipEntity.Role.ADMIN
                || role == OrganizationMembershipEntity.Role.MANAGER;
        };
    }

    /** Backward-compatible internal entry point for the existing ORG service. */
    public UUID requireOrganizationWriter(UUID actorId,UUID tenantId) {
        return require(actorId,tenantId,DomainPermission.ORGANIZATION_LOCATION_WRITE).organizationId();
    }
}

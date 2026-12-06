package kz.rm.tasks;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * RM-TASK-01A: tenant-owned employee task lifecycle, service-only.
 * No customer PII, automated scheduling, CRM linkage or notifications.
 */
@Service
public class TaskService {
    public record Task(UUID tenantId, UUID id, String title, UUID assigneeUserId,
                       UUID createdBy, TaskState state, Instant dueAt, long version) {}
    public record Event(UUID id, UUID taskId, UUID actorUserId, String action,
                        TaskState from, TaskState to, Long previousVersion,
                        long newVersion, Instant occurredAt,
                        UUID previousAssigneeUserId, UUID nextAssigneeUserId,
                        Instant previousDueAt, Instant nextDueAt, String reasonCode) {}

    // TASK_EXECUTE is never granted by legacy (non-enforced) IAM.
    // Keep the predicate identical for manager review and locked recovery.
    private static final String EXECUTABLE_ASSIGNEE = """
        SELECT 1 FROM public.iam_workspace w
        JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
        JOIN public.iam_user_account u ON u.id=m.user_id
        JOIN public.iam_tenant_rbac_config cfg ON cfg.tenant_id=w.id AND cfg.enforced=TRUE
        WHERE w.id=t.tenant_id AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
          AND m.user_id=t.assignee_user_id AND m.status='ACTIVE'
          AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
          AND EXISTS (
            SELECT 1 FROM public.iam_tenant_user_role a
            JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id
            JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
            WHERE a.tenant_id=w.id AND a.user_id=m.user_id AND r.active=TRUE
              AND p.permission_code='TASK_EXECUTE'
          )
        """;

    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final Clock clock;
    private String assigneeAccountLockSql;
    private boolean postgres;
    private TaskTimingProjectionWriter projectionWriter;
    private kz.rm.iam.ReportingHierarchyService hierarchy;
    @org.springframework.beans.factory.annotation.Autowired
    void setReportingHierarchy(kz.rm.iam.ReportingHierarchyService hierarchy){this.hierarchy=hierarchy;}

    @org.springframework.beans.factory.annotation.Autowired
    void setProjectionWriter(TaskTimingProjectionWriter writer){this.projectionWriter=writer;}

    private void refreshProjection(UUID tenant,UUID id,long version){
        if(projectionWriter!=null&&projectionWriter.enabled())projectionWriter.refreshOwner(tenant,id,version);
    }

    public TaskService(JdbcTemplate jdbc, TenantAuthorization authorization, Clock clock) {
        this.jdbc=jdbc;
        this.authorization=authorization;
        this.clock=clock;
    }

    @PostConstruct
    void initializeAssigneeLock() {
        String database=jdbc.execute((ConnectionCallback<String>) c->
            c.getMetaData().getDatabaseProductName());
        postgres=database!=null && database.toLowerCase(java.util.Locale.ROOT).contains("postgresql");
        String lock=postgres?"FOR SHARE":"FOR UPDATE";
        assigneeAccountLockSql="SELECT status FROM public.iam_user_account WHERE id=? "+lock;
    }

    private UUID admit(VerifiedActor actor, UUID tenant, DomainPermission permission) {
        if(actor==null || tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        authorization.requireForCommand(actor.userId(),tenant,permission);
        return actor.userId();
    }

    private void requireRecipient(VerifiedActor actor,UUID tenant,UUID recipient,boolean recovery){
        if(recovery)hierarchy.requireRecoveryOwner(actor,tenant);
        else if(!actor.userId().equals(recipient)&&!hierarchy.isDirectReport(actor,tenant,recipient))
            throw new SecurityException("TASK_REPORTING_SCOPE_DENIED");
        authorization.requireForCommand(recipient,tenant,DomainPermission.TASK_EXECUTE);
    }

    private void requireTaskScope(VerifiedActor actor,UUID tenant,UUID task,boolean recovery){
        if(recovery){hierarchy.requireRecoveryOwner(actor,tenant);return;}
        UUID user=actor.userId();
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM crm.task_item t WHERE t.tenant_id=? AND t.id=? AND "+TaskTimingEngine.calendarVisibility(true)+")",
                Boolean.class,tenant,task,user,user,user)))
            throw new SecurityException("TASK_NOT_ACCESSIBLE");
    }

    /** Shared creation admission; never grants a role or returns reusable authority.
     * CRM callers must use this before their source-row or replay queries. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void requireCreationScope(VerifiedActor actor,UUID tenant,UUID assignee){
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        authorization.fenceTaskAccounts(actor,assignee);
        hierarchy.requireManagementScope(actor,tenant);
        requireMember(tenant,assignee);
        requireRecipient(actor,tenant,assignee,false);
    }

    @Transactional
    public Task create(VerifiedActor actor, UUID tenant, String title, UUID assignee,
                       Instant dueAt, String requestKey) {
        if(title==null || title.isBlank() || title.length()>180
                || title.chars().anyMatch(c->Character.isISOControl((char)c))
                || assignee==null || dueAt==null
                || requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("TASK_CREATE_INVALID");
        requireCreationScope(actor,tenant,assignee);
        UUID creator=actor.userId();
        String cleanTitle=TaskTitlePolicy.requireApproved(title);
        String fingerprint=sha(tenant+"|"+cleanTitle+"|"+assignee+"|"+dueAt);
        lockRequestStripe(requestKey);
        record Existing(UUID id,String fingerprint,UUID creator) {}
        Existing old=jdbc.query("""
            SELECT id,request_sha256,created_by FROM crm.task_item
            WHERE tenant_id=? AND created_request_key=?
            """,rs->rs.next()?new Existing(rs.getObject(1,UUID.class),rs.getString(2),
                rs.getObject(3,UUID.class)):null,tenant,requestKey);
        if(old!=null) {
            if(!old.fingerprint().equals(fingerprint)||!creator.equals(old.creator()))
                throw new TaskConflictException("TASK_REQUEST_REPLAY_CONFLICT");
            lockTaskCurrent(tenant,old.id());
            requireTaskScope(actor,tenant,old.id(),false);
            return load(tenant,old.id());
        }
        Instant now=clock.instant();
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.task_item
              (tenant_id,id,assignee_user_id,status,due_at,created_at,row_version,
               title,created_by,created_request_key,request_sha256,updated_at)
            VALUES (?,?,?,'OPEN',?,?,0,?,?,?,?,?)
            """,tenant,id,assignee,Timestamp.from(dueAt),Timestamp.from(now),
            cleanTitle,creator,requestKey,fingerprint,Timestamp.from(now));
        event(tenant,id,creator,"CREATED",null,TaskState.OPEN,null,0L,null,assignee);
        return load(tenant,id);
    }

    // Internal lock hint only. Never return this value to an HTTP client or
    // authorize from it. The locked task must agree before any mutation.
    UUID recoveryAssigneeHint(UUID tenant,UUID id){
        return jdbc.query("SELECT assignee_user_id FROM crm.task_item WHERE tenant_id=? AND id=?",
            rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,id);
    }

    private void precheckRecoveryOwner(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        UUID user=actor.userId();
        authorization.require(user,tenant,DomainPermission.TENANT_RBAC_MANAGE);
        authorization.require(user,tenant,DomainPermission.TASK_MANAGE);
        authorization.require(user,tenant,DomainPermission.TASK_READ);
    }

    private void fenceRecoveryParticipants(VerifiedActor actor,UUID previous,UUID recipient){
        var accounts=new java.util.TreeSet<UUID>();
        accounts.add(actor.userId());
        if(previous!=null)accounts.add(previous);
        if(recipient!=null)accounts.add(recipient);
        for(UUID account:accounts){
            String status=jdbc.query(assigneeAccountLockSql,rs->rs.next()?rs.getString(1):null,account);
            if(status==null)throw new SecurityException("TASK_ACCOUNT_NOT_ACCESSIBLE");
            if((account.equals(actor.userId())||account.equals(recipient))&&!"ACTIVE".equals(status))
                throw new SecurityException("TASK_ACCOUNT_NOT_ACCESSIBLE");
        }
    }

    private void requireRecoverableAssignee(UUID tenant,Task before,UUID observed){
        if(!java.util.Objects.equals(before.assigneeUserId(),observed))
            throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.assigneeUserId()!=null && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM crm.task_item t WHERE t.tenant_id=? AND t.id=? AND EXISTS ("+EXECUTABLE_ASSIGNEE+"))",
                Boolean.class,tenant,before.id())))
            throw new TaskConflictException("TASK_ASSIGNEE_AVAILABLE");
    }

    @Transactional
    public Task assign(VerifiedActor actor, UUID tenant, UUID id, UUID assignee,
                       long expectedVersion) {
        return assign(actor,tenant,id,assignee,expectedVersion,null);
    }

    @Transactional
    public Task assign(VerifiedActor actor, UUID tenant, UUID id, UUID assignee,
                       long expectedVersion,String requestKey) {
        return assignInternal(actor,tenant,id,assignee,expectedVersion,requestKey,false,null);
    }

    private Task assignInternal(VerifiedActor actor,UUID tenant,UUID id,UUID assignee,
                       long expectedVersion,String requestKey,boolean recovery,UUID observedAssignee) {
        if(assignee==null)throw new IllegalArgumentException("TASK_ASSIGNEE_REQUIRED");
        if(recovery){
            precheckRecoveryOwner(actor,tenant);
            fenceRecoveryParticipants(actor,observedAssignee,assignee);
        }else authorization.fenceTaskAccounts(actor,assignee);
        UUID manager=admit(actor,tenant,DomainPermission.TASK_MANAGE);
        hierarchy.requireManagementScope(actor,tenant);
        requireMember(tenant,assignee);
        requireRecipient(actor,tenant,assignee,recovery);
        if(expectedVersion<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|"+(recovery?"OWNER_RECOVERY_ASSIGNED":"ASSIGNED")+"|"+assignee+"|"+expectedVersion);
        if(requestKey!=null)lockRequestStripe(requestKey);
        // Both transports must authorize the same locked object before a
        // version conflict or receipt can expose its state. The recipient
        // account and eligibility were already fenced above.
        Task before=lockTaskCurrent(tenant,id);
        requireTaskScope(actor,tenant,id,recovery);
        if(requestKey!=null) {
            Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        if(before.version()!=expectedVersion)throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=TaskState.OPEN && before.state()!=TaskState.BLOCKED
                && before.state()!=TaskState.QUEUED)
            throw new TaskConflictException("TASK_REASSIGN_STATE_INVALID");
        if(recovery)requireRecoverableAssignee(tenant,before,observedAssignee);
        if(before.state()!=TaskState.QUEUED
                && java.util.Objects.equals(before.assigneeUserId(),assignee)){
            // A keyed success must have an immutable receipt. No synthetic event.
            if(requestKey!=null)throw new TaskConflictException("TASK_NO_CHANGE");
            return before;
        }
        if(before.state()==TaskState.QUEUED) {
            int updated=jdbc.update("""
                UPDATE crm.task_item SET assignee_user_id=?,status='OPEN',
                    row_version=row_version+1,updated_at=?
                WHERE tenant_id=? AND id=? AND row_version=?
                """,assignee,Timestamp.from(clock.instant()),tenant,id,expectedVersion);
            if(updated!=1)throw new TaskConflictException("TASK_CONCURRENT_MODIFICATION");
        } else {
            update(tenant,id,expectedVersion,"assignee_user_id",assignee);
        }
        event(tenant,id,manager,"ASSIGNED",before.state(),
                before.state()==TaskState.QUEUED?TaskState.OPEN:before.state(),
                expectedVersion,expectedVersion+1,before.assigneeUserId(),assignee,
                requestKey,fingerprint);
        return load(tenant,id);
    }

    /** Ordinary assignment adapter, with identical admission for both transports. */
    @Transactional
    public Task assignForRecovery(VerifiedActor actor,UUID tenant,UUID id,UUID assignee,
                                  long expectedVersion,String requestKey) {
        return assignInternal(actor,tenant,id,assignee,expectedVersion,requestKey,false,null);
    }

    @Transactional
    public Task ownerAssignForRecovery(VerifiedActor actor,UUID tenant,UUID id,UUID assignee,long version,String key){
        precheckRecoveryOwner(actor,tenant);
        return assignInternal(actor,tenant,id,assignee,version,key,true,recoveryAssigneeHint(tenant,id));
    }

    /** Native adapter supplies the same hint it used for sorted account locks. */
    @Transactional
    public Task ownerAssignForRecovery(VerifiedActor actor,UUID tenant,UUID id,UUID assignee,long version,String key,UUID observedAssignee){
        return assignInternal(actor,tenant,id,assignee,version,key,true,observedAssignee);
    }

    /**
     * Manager changes operational due date without mutating the originating CRM
     * interaction. Only OPEN, IN_PROGRESS or BLOCKED tasks may be rescheduled.
     * A keyed retry is authorized anew and must match the exact command.
     */
    @Transactional
    public Task reschedule(VerifiedActor actor,UUID tenant,UUID id,Instant newDue,
                           long expectedVersion,String requestKey) {
        // Management scope already fences TASK_MANAGE and TASK_READ in this transaction.
        // Avoid a second identical TASK_MANAGE admission before the locked task check.
        hierarchy.requireManagementScope(actor,tenant);
        UUID manager=actor.userId();
        if(id==null||newDue==null||expectedVersion<0)
            throw new IllegalArgumentException("TASK_DUE_DATE_INVALID");
        if(requestKey!=null)lockRequestStripe(requestKey);
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|DUE_DATE_CHANGED|"+newDue+"|"+expectedVersion);
        Task before=lockTaskCurrent(tenant,id);
        // For a locked row the creator/assignee branch is identical to
        // calendarVisibility(true). Managers of other employees still require
        // the live reporting-line SQL check; IAM admission remains mandatory.
        UUID scopedActor=actor.userId();
        if(!postgres||(!scopedActor.equals(before.createdBy())&&!scopedActor.equals(before.assigneeUserId())))
            requireTaskScope(actor,tenant,id,false);
        if(requestKey!=null) {
            Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        if(before.version()!=expectedVersion)
            throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=TaskState.OPEN && before.state()!=TaskState.IN_PROGRESS
                && before.state()!=TaskState.BLOCKED)
            throw new TaskConflictException("TASK_RESCHEDULE_TERMINAL");
        if(newDue.equals(before.dueAt())){
            if(requestKey!=null)throw new TaskConflictException("TASK_NO_CHANGE");
            return before;
        }
        String update="""
            UPDATE crm.task_item
            SET due_at=?,row_version=row_version+1,updated_at=?
            WHERE tenant_id=? AND id=? AND row_version=?
            """;
        if(postgres){
            // Admission, stripe lock, fresh task lock, scope, replay and
            // expected version checks above are unchanged. PostgreSQL executes
            // the owner mutation and immutable receipt in one round trip;
            // the event depends on the successfully updated row (RETURNING).
            // Projection refresh remains a subsequent statement in the same
            // transaction so it sees the new task and event together.
            var rows=jdbc.query("""
                WITH changed AS (
                    UPDATE crm.task_item
                    SET due_at=?,row_version=row_version+1,updated_at=?
                    WHERE tenant_id=? AND id=? AND row_version=?
                    RETURNING tenant_id,id,title,assignee_user_id,created_by,status,due_at,row_version
                ), receipt AS (
                    INSERT INTO crm.task_event
                     (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,
                      previous_version,new_version,occurred_at,
                      previous_assignee_user_id,next_assignee_user_id,
                      request_key,request_sha256,previous_due_at,next_due_at)
                    SELECT c.tenant_id,CAST(? AS UUID),c.id,CAST(? AS UUID),'DUE_DATE_CHANGED',
                           c.status,c.status,c.row_version-1,c.row_version,?,
                           c.assignee_user_id,c.assignee_user_id,?,?,?,c.due_at
                    FROM changed c
                    RETURNING tenant_id,task_id,new_version
                )
                SELECT c.* FROM changed c JOIN receipt r
                  ON r.tenant_id=c.tenant_id AND r.task_id=c.id AND r.new_version=c.row_version
                """,(rs,n)->map(rs),
                Timestamp.from(newDue),Timestamp.from(clock.instant()),tenant,id,expectedVersion,
                UUID.randomUUID(),manager,Timestamp.from(clock.instant()),requestKey,fingerprint,
                before.dueAt()==null?null:Timestamp.from(before.dueAt()));
            if(rows.size()!=1)throw new TaskConflictException("TASK_CONCURRENT_MODIFICATION");
            refreshProjection(tenant,id,expectedVersion+1);
            return rows.getFirst();
        }
        int n=jdbc.update(update,Timestamp.from(newDue),Timestamp.from(clock.instant()),tenant,id,expectedVersion);
        if(n!=1)throw new TaskConflictException("TASK_CONCURRENT_MODIFICATION");
        eventDue(tenant,id,manager,before,expectedVersion,requestKey,
                 fingerprint,newDue);
        return load(tenant,id);
    }

    private void eventDue(UUID tenant,UUID id,UUID actor,Task previous,long version,
                          String requestKey,String fingerprint,Instant nextDue) {
        jdbc.update("""
            INSERT INTO crm.task_event
             (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,
              previous_version,new_version,occurred_at,
              previous_assignee_user_id,next_assignee_user_id,
              request_key,request_sha256,previous_due_at,next_due_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),id,actor,"DUE_DATE_CHANGED",
            previous.state().name(),previous.state().name(),version,version+1,
            Timestamp.from(clock.instant()),previous.assigneeUserId(),
            previous.assigneeUserId(),requestKey,fingerprint,
            previous.dueAt()==null?null:Timestamp.from(previous.dueAt()),
            Timestamp.from(nextDue));
        refreshProjection(tenant,id,version+1);
    }

    /**
     * Explicit stop-work for an unavailable assignee. The manager does not
     * impersonate the employee; the ordinary employee block command is unchanged.
     * A successful keyed retry follows the existing receipt/supersession contract.
     */
    @Transactional
    public Task stopUnavailableAssigneeWork(VerifiedActor actor,UUID tenant,UUID id,
                                            long expectedVersion,String requestKey) {
        return stopUnavailableAssigneeWorkInternal(actor,tenant,id,null,expectedVersion,requestKey);
    }

    /** Native adapter prelocks the observed assignee account in UUID order. */
    @Transactional
    public Task stopUnavailableAssigneeWork(VerifiedActor actor,UUID tenant,UUID id,
                                            UUID expectedAssignee,long expectedVersion,String requestKey) {
        if(expectedAssignee==null)throw new IllegalArgumentException("TASK_ASSIGNEE_REQUIRED");
        return stopUnavailableAssigneeWorkInternal(actor,tenant,id,expectedAssignee,expectedVersion,requestKey);
    }

    private Task stopUnavailableAssigneeWorkInternal(VerifiedActor actor,UUID tenant,UUID id,
                                            UUID expectedAssignee,long expectedVersion,String requestKey) {
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        if(id==null||expectedVersion<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        if(requestKey==null||!requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("TASK_REQUEST_KEY_INVALID");
        UUID manager=actor.userId();
        // Non-locking permission precheck and tenant-scoped candidate read only.
        // No mutation or admission is based on this possibly stale snapshot.
        authorization.require(manager,tenant,DomainPermission.TENANT_RBAC_MANAGE);
        authorization.require(manager,tenant,DomainPermission.TASK_MANAGE);
        authorization.require(manager,tenant,DomainPermission.TASK_READ);
        // Native requests already fence their explicit expected assignee.
        // Legacy callers only obtain a non-authoritative account hint here.
        // Do not lock a newly observed account after the native account set.
        UUID observedAssignee=expectedAssignee!=null?expectedAssignee:recoveryAssigneeHint(tenant,id);
        // Account fences BEFORE workspace admission; same UUID ordering as
        // membership restoration. Global restoration is fenced too.
        var accounts=new java.util.TreeSet<UUID>();
        accounts.add(manager);
        if(observedAssignee!=null)accounts.add(observedAssignee);
        for(UUID account:accounts) {
            String status=jdbc.query(assigneeAccountLockSql,rs->
                rs.next()?rs.getString(1):null,account);
            if(status==null)throw new SecurityException("TASK_ACCOUNT_NOT_ACCESSIBLE");
        }
        hierarchy.requireRecoveryOwner(actor,tenant);
        lockRequestStripe(requestKey);
        String fingerprint=sha(tenant+"|"+id+"|RECOVERY_BLOCKED|"+expectedVersion);
        Task before=lockTaskCurrent(tenant,id);
        // Validate the explicit identity only after fresh owner admission and
        // the canonical lock, before disclosing a receipt or CAS conflict.
        if(expectedAssignee!=null&&!expectedAssignee.equals(before.assigneeUserId()))
            throw new TaskConflictException("TASK_STALE_VERSION");
        Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
        if(replay!=null)return replay;
        if(before.version()!=expectedVersion
                ||!java.util.Objects.equals(before.assigneeUserId(),observedAssignee))
            throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=TaskState.IN_PROGRESS||before.assigneeUserId()==null)
            throw new TaskConflictException("TASK_RECOVERY_STATE_INVALID");
        // Account and workspace fences serialize account, membership and RBAC
        // writers. The canonical task is locked and its assignee rechecked.
        Boolean active=jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM crm.task_item t WHERE t.tenant_id=? AND t.id=? AND EXISTS ("
                +EXECUTABLE_ASSIGNEE+"))",Boolean.class,tenant,id);
        if(Boolean.TRUE.equals(active))
            throw new TaskConflictException("TASK_ASSIGNEE_AVAILABLE");
        actor.userId();
        update(tenant,id,expectedVersion,"status",TaskState.BLOCKED.name());
        eventWithReason(tenant,id,manager,"BLOCKED",TaskState.IN_PROGRESS,TaskState.BLOCKED,
            expectedVersion,expectedVersion+1,before.assigneeUserId(),before.assigneeUserId(),
            requestKey,fingerprint,"ASSIGNEE_UNAVAILABLE");
        return load(tenant,id);
    }

    /**
     * Return an unstarted or blocked task to the manager-owned queue.  The
     * assignee is explicitly cleared, so a previous employee cannot execute it.
     * An IN_PROGRESS task must be blocked before it can be requeued.
     */
    @Transactional
    public Task requeue(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,
                        String requestKey) {
        return requeueInternal(actor,tenant,id,expectedVersion,requestKey,false,null);
    }

    /** Explicit owner responsibility recovery; not an ordinary manager queue command. */
    @Transactional
    public Task ownerRequeueForRecovery(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,String requestKey){
        precheckRecoveryOwner(actor,tenant);
        return requeueInternal(actor,tenant,id,expectedVersion,requestKey,true,recoveryAssigneeHint(tenant,id));
    }

    @Transactional
    public Task ownerRequeueForRecovery(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,String requestKey,UUID observedAssignee){
        return requeueInternal(actor,tenant,id,expectedVersion,requestKey,true,observedAssignee);
    }

    private Task requeueInternal(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,
                                 String requestKey,boolean recovery,UUID observedAssignee){
        if(recovery){
            precheckRecoveryOwner(actor,tenant);
            fenceRecoveryParticipants(actor,observedAssignee,null);
            hierarchy.requireRecoveryOwner(actor,tenant);
        }else hierarchy.requireManagementScope(actor,tenant);
        UUID manager=actor.userId();
        if(id==null||expectedVersion<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        if(requestKey!=null)lockRequestStripe(requestKey);
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|"+(recovery?"OWNER_RECOVERY_REQUEUE":"RETURNED_TO_QUEUE")+"|"+expectedVersion);
        Task before=lockTaskCurrent(tenant,id);
        requireTaskScope(actor,tenant,id,recovery);
        if(requestKey!=null) {
            Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        if(before.version()!=expectedVersion)throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=TaskState.OPEN && before.state()!=TaskState.BLOCKED)
            throw new TaskConflictException("TASK_REQUEUE_STATE_INVALID");
        if(recovery)requireRecoverableAssignee(tenant,before,observedAssignee);
        int updated=jdbc.update("""
            UPDATE crm.task_item SET assignee_user_id=NULL,status='QUEUED',
                row_version=row_version+1,updated_at=?
            WHERE tenant_id=? AND id=? AND row_version=?
            """,Timestamp.from(clock.instant()),tenant,id,expectedVersion);
        if(updated!=1)throw new TaskConflictException("TASK_CONCURRENT_MODIFICATION");
        eventWithReason(tenant,id,manager,"REQUEUED",before.state(),TaskState.QUEUED,
            expectedVersion,expectedVersion+1,before.assigneeUserId(),null,
            requestKey,fingerprint,"RETURNED_TO_QUEUE");
        return load(tenant,id);
    }

    /**
     * Explicit manager cancellation: not the same operation as archiving.
     * A completed or archived task retains its original completion evidence.
     */
    @Transactional
    public Task cancel(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,
                       String requestKey) {
        UUID manager=admit(actor,tenant,DomainPermission.TASK_MANAGE);
        hierarchy.requireManagementScope(actor,tenant);
        return cancelAdmitted(actor,tenant,id,manager,expectedVersion,requestKey,"MANAGER_CANCELLED");
    }

    /**
     * A cancellation due to its CRM source requires an actually CANCELLED,
     * tenant-owned interaction and both TASK_MANAGE and CRM_READ.  The CRM row
     * is locked before the task row to serialize with interaction transitions.
     */
    @Transactional
    public Task cancelForSource(VerifiedActor actor,UUID tenant,UUID interactionId,
                                UUID id,long expectedVersion,String requestKey) {
        UUID manager=admit(actor,tenant,DomainPermission.TASK_MANAGE);
        authorization.requireForCommand(manager,tenant,DomainPermission.CRM_READ);
        if(interactionId==null||id==null)
            throw new IllegalArgumentException("TASK_CRM_RECONCILE_INVALID");
        List<UUID> rows=jdbc.query("""
            SELECT i.id FROM crm.customer_interaction i
            JOIN crm.task_crm_followup l ON l.tenant_id=i.tenant_id
              AND l.interaction_id=i.id
            WHERE i.tenant_id=? AND i.id=? AND l.task_id=?
                AND i.status='CANCELLED'
            FOR UPDATE OF i
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,interactionId,id);
        if(rows.isEmpty())throw new TaskConflictException("TASK_CRM_SOURCE_NOT_CANCELLED");
        hierarchy.requireManagementScope(actor,tenant);
        return cancelAdmitted(actor,tenant,id,manager,expectedVersion,requestKey,"SOURCE_CANCELLED");
    }

    private Task cancelAdmitted(VerifiedActor actor,UUID tenant,UUID id,UUID manager,long expectedVersion,
                                String requestKey,String reason) {
        if(id==null||expectedVersion<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        if(requestKey!=null)lockRequestStripe(requestKey);
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|CANCELLED|"+reason+"|"+expectedVersion);
        Task before=lockTaskCurrent(tenant,id);
        requireTaskScope(actor,tenant,id,false);
        if(requestKey!=null) {
            Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        if(before.version()!=expectedVersion)throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()==TaskState.COMPLETED||before.state()==TaskState.ARCHIVED
                ||before.state()==TaskState.CANCELLED)
            throw new TaskConflictException("TASK_CANCEL_TERMINAL");
        update(tenant,id,expectedVersion,"status",TaskState.CANCELLED.name());
        eventWithReason(tenant,id,manager,"CANCELLED",before.state(),TaskState.CANCELLED,
            expectedVersion,expectedVersion+1,before.assigneeUserId(),
            before.assigneeUserId(),requestKey,fingerprint,reason);
        return load(tenant,id);
    }

    private void eventWithReason(UUID tenant,UUID id,UUID actor,String action,
                                 TaskState from,TaskState to,long previous,long next,
                                 UUID formerAssignee,UUID currentAssignee,
                                 String requestKey,String fingerprint,String reason) {
        jdbc.update("""
            INSERT INTO crm.task_event
             (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,
              previous_version,new_version,occurred_at,previous_assignee_user_id,
              next_assignee_user_id,request_key,request_sha256,reason_code)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),id,actor,action,from.name(),to.name(),
            previous,next,Timestamp.from(clock.instant()),formerAssignee,currentAssignee,
            requestKey,fingerprint,reason);
        refreshProjection(tenant,id,next);
    }

    @Transactional
    public Task start(VerifiedActor actor,UUID tenant,UUID id,long version) {
        return start(actor,tenant,id,version,null);
    }

    @Transactional
    public Task start(VerifiedActor actor,UUID tenant,UUID id,long version,String requestKey) {
        return move(actor,tenant,id,version,TaskState.OPEN,TaskState.IN_PROGRESS,"STARTED",requestKey);
    }

    @Transactional
    public Task block(VerifiedActor actor,UUID tenant,UUID id,long version) {
        return block(actor,tenant,id,version,null);
    }

    @Transactional
    public Task block(VerifiedActor actor,UUID tenant,UUID id,long version,String requestKey) {
        return move(actor,tenant,id,version,TaskState.IN_PROGRESS,TaskState.BLOCKED,"BLOCKED",requestKey);
    }

    @Transactional
    public Task resume(VerifiedActor actor,UUID tenant,UUID id,long version) {
        return resume(actor,tenant,id,version,null);
    }

    @Transactional
    public Task resume(VerifiedActor actor,UUID tenant,UUID id,long version,String requestKey) {
        return move(actor,tenant,id,version,TaskState.BLOCKED,TaskState.IN_PROGRESS,"RESUMED",requestKey);
    }

    @Transactional
    public Task complete(VerifiedActor actor,UUID tenant,UUID id,long version) {
        return complete(actor,tenant,id,version,null);
    }

    @Transactional
    public Task complete(VerifiedActor actor,UUID tenant,UUID id,long version,String requestKey) {
        return move(actor,tenant,id,version,TaskState.IN_PROGRESS,TaskState.COMPLETED,"COMPLETED",requestKey);
    }

    @Transactional
    public Task archive(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion) {
        return archive(actor,tenant,id,expectedVersion,null);
    }

    @Transactional
    public Task archive(VerifiedActor actor,UUID tenant,UUID id,long expectedVersion,
                        String requestKey) {
        UUID manager=admit(actor,tenant,DomainPermission.TASK_MANAGE);
        hierarchy.requireManagementScope(actor,tenant);
        if(expectedVersion<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|ARCHIVED|"+expectedVersion);
        if(requestKey!=null) {
            lockRequestStripe(requestKey);
            lockTaskCurrent(tenant,id);requireTaskScope(actor,tenant,id,false);
            Task replay=loadReplayed(tenant,manager,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        Task before=lockTaskCurrent(tenant,id);
        requireTaskScope(actor,tenant,id,false);
        if(before.version()!=expectedVersion)throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=TaskState.COMPLETED)
            throw new TaskConflictException("TASK_ARCHIVE_REQUIRES_COMPLETED");
        update(tenant,id,expectedVersion,"status",TaskState.ARCHIVED.name());
        event(tenant,id,manager,"ARCHIVED",before.state(),TaskState.ARCHIVED,
                expectedVersion,expectedVersion+1,before.assigneeUserId(),before.assigneeUserId(),
                requestKey,fingerprint);
        return load(tenant,id);
    }

    private record CommandReceipt(UUID taskId,String fingerprint,long version) {}

    private Task move(VerifiedActor actor,UUID tenant,UUID id,long version,
                      TaskState from,TaskState to,String action,String requestKey) {
        UUID employee=admit(actor,tenant,DomainPermission.TASK_EXECUTE);
        if(version<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        if(requestKey!=null)lockRequestStripe(requestKey);
        String fingerprint=requestKey==null?null:
            sha(tenant+"|"+id+"|"+action+"|"+version+"|"+from+"|"+to);
        // Lock canonical task before looking up the receipt. Concurrent same-task
        // retries therefore observe the first transaction's committed event.
        Task before=lockTaskCurrent(tenant,id);
        // Reauthorize the current assignee before exposing receipt or CAS state.
        if(!employee.equals(before.assigneeUserId()))
            throw new SecurityException("TASK_ASSIGNEE_ONLY");
        if(requestKey!=null) {
            Task replay=loadReplayed(tenant,employee,id,requestKey,fingerprint);
            if(replay!=null)return replay;
        }
        if(before.version()!=version)throw new TaskConflictException("TASK_STALE_VERSION");
        if(before.state()!=from)
            throw new TaskConflictException("TASK_TRANSITION_INVALID");
        update(tenant,id,version,"status",to.name());
        event(tenant,id,employee,action,from,to,version,version+1,
            before.assigneeUserId(),before.assigneeUserId(),requestKey,fingerprint);
        return load(tenant,id);
    }

    @Transactional
    public Task getMine(VerifiedActor actor,UUID tenant,UUID id) {
        UUID user=admit(actor,tenant,DomainPermission.TASK_READ);
        Task task=load(tenant,id);
        if(!user.equals(task.assigneeUserId())&&!user.equals(task.createdBy()))
            throw new SecurityException("TASK_NOT_ACCESSIBLE");
        return task;
    }

    /**
     * Manager-only operational queue. Task owner/assignee lookup remains separate.
     * Keyset paging avoids OFFSET drift when tasks are claimed concurrently;
     * results are not a cross-request repeatable-read snapshot.
     */
    public record QueuePage(List<Task> items, UUID nextAfterId) {}

    @Transactional
    public QueuePage managerQueue(VerifiedActor actor,UUID tenant,int limit,UUID afterId) {
        return scopedManagerQueue(actor,tenant,limit,afterId);
    }

    @Transactional
    public QueuePage scopedManagerQueue(VerifiedActor actor,UUID tenant,int limit,UUID afterId){
        hierarchy.requireManagementScope(actor,tenant);
        UUID user=actor.userId();
        if(limit<1||limit>100)throw new IllegalArgumentException("TASK_QUEUE_PAGE_INVALID");
        String sql="SELECT t.tenant_id,t.id,t.title,t.assignee_user_id,t.created_by,t.status,t.due_at,t.row_version FROM crm.task_item t WHERE t.tenant_id=? AND t.status='QUEUED' AND "+
            TaskTimingEngine.calendarVisibility(true)+(afterId==null?"":" AND t.id>?")+" ORDER BY t.id LIMIT ?";
        var args=new ArrayList<Object>(List.of(tenant,user,user,user));
        if(afterId!=null)args.add(afterId);
        args.add(limit+1);
        var rows=jdbc.query(sql,(rs,n)->map(rs),args.toArray());
        var page=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        return new QueuePage(page,rows.size()>limit?page.getLast().id():null);
    }

    /**
     * Manager's read-only responsibility review after account, membership or effective TASK_EXECUTE loss.
     * The canonical task and its previous assignee remain unchanged. A fresh
     * scoped read excludes terminal/queued tasks and reactivated assignees.
     * Keyset pages are live, not a frozen snapshot.
     */
    @Transactional
    public QueuePage ownerUnavailableAssigneeTasks(VerifiedActor actor,UUID tenant,UUID assignee,int limit,UUID afterId){
        hierarchy.requireRecoveryOwner(actor,tenant);
        return unavailableAssigneePage(actor,tenant,assignee,limit,afterId,true);
    }

    @Transactional
    public QueuePage managerUnavailableAssigneeTasks(VerifiedActor actor,UUID tenant,
                                                      int limit,UUID afterId) {
        return managerUnavailableAssigneeTasks(actor,tenant,null,limit,afterId);
    }

    @Transactional
    public QueuePage managerUnavailableAssigneeTasks(VerifiedActor actor,UUID tenant,
                                                      UUID assignee,int limit,UUID afterId) {
        hierarchy.requireManagementScope(actor,tenant);
        return unavailableAssigneePage(actor,tenant,assignee,limit,afterId,false);
    }

    private QueuePage unavailableAssigneePage(VerifiedActor actor,UUID tenant,UUID assignee,int limit,UUID afterId,boolean ownerRecovery){
        UUID manager=actor.userId();
        if(limit<1||limit>100)throw new IllegalArgumentException("TASK_QUEUE_PAGE_INVALID");
        String sql="""
            SELECT t.tenant_id,t.id,t.title,t.assignee_user_id,t.created_by,
                   t.status,t.due_at,t.row_version
            FROM crm.task_item t
            WHERE t.tenant_id=? AND t.assignee_user_id IS NOT NULL
              AND t.status IN ('OPEN','IN_PROGRESS','BLOCKED')
              AND NOT EXISTS (
            """+EXECUTABLE_ASSIGNEE+")"
            +(ownerRecovery?"":" AND "+TaskTimingEngine.calendarVisibility(true))
            +(assignee==null?"":" AND t.assignee_user_id=? ")
            +(afterId==null?"":" AND t.id>? ")+" ORDER BY t.id ASC LIMIT ?";
        var args=new ArrayList<Object>();
        args.add(tenant);
        if(!ownerRecovery){args.add(manager);args.add(manager);args.add(manager);}
        if(assignee!=null)args.add(assignee);
        if(afterId!=null)args.add(afterId);
        args.add(limit+1);
        List<Task> rows=jdbc.query(sql,(rs,n)->map(rs),args.toArray());
        boolean hasMore=rows.size()>limit;
        List<Task> page=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        return new QueuePage(page,hasMore?page.getLast().id():null);
    }

    @Transactional
    public List<Task> listMine(VerifiedActor actor,UUID tenant,TaskState state,
                               int limit,int offset) {
        UUID user=admit(actor,tenant,DomainPermission.TASK_READ);
        if(limit<1||limit>100||offset<0||offset>100000)
            throw new IllegalArgumentException("TASK_PAGE_INVALID");
        String sql="""
            SELECT tenant_id,id,title,assignee_user_id,created_by,status,due_at,row_version
            FROM crm.task_item
            WHERE tenant_id=? AND (assignee_user_id=? OR created_by=?)
            """+(state==null?"":" AND status=? ")
            +" ORDER BY due_at ASC,id ASC LIMIT ? OFFSET ?";
        var args=new ArrayList<Object>(List.of(tenant,user,user));
        if(state!=null)args.add(state.name());
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql,(rs,n)->map(rs),args.toArray());
    }

    @Transactional
    public List<Event> historyMine(VerifiedActor actor,UUID tenant,UUID id,int limit) {
        getMine(actor,tenant,id);
        return historyAdmitted(tenant,id,limit);
    }

    private List<Event> historyAdmitted(UUID tenant,UUID id,int limit) {
        if(limit<1||limit>100)throw new IllegalArgumentException("TASK_HISTORY_LIMIT_INVALID");
        return jdbc.query("""
            SELECT id,task_id,actor_user_id,action_code,from_state,to_state,
                   previous_version,new_version,occurred_at,
                   previous_assignee_user_id,next_assignee_user_id,
                   previous_due_at,next_due_at,reason_code
            FROM crm.task_event WHERE tenant_id=? AND task_id=?
            ORDER BY new_version DESC LIMIT ?
            """,(rs,n)->new Event(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getString(4),
                rs.getString(5)==null?null:TaskState.valueOf(rs.getString(5)),
                TaskState.valueOf(rs.getString(6)),
                rs.getObject(7)==null?null:rs.getLong(7),rs.getLong(8),
                rs.getTimestamp(9).toInstant(),
                rs.getObject(10,UUID.class),rs.getObject(11,UUID.class),
                rs.getTimestamp(12)==null?null:rs.getTimestamp(12).toInstant(),
                rs.getTimestamp(13)==null?null:rs.getTimestamp(13).toInstant(),
                rs.getString(14)),tenant,id,limit);
    }

    /** Management visibility is identical to the canonical manager calendar. */
    @Transactional
    public Task managerDetail(VerifiedActor actor,UUID tenant,UUID id) {
        hierarchy.requireManagementScope(actor,tenant);
        UUID user=actor.userId();
        var rows=jdbc.query("SELECT t.tenant_id,t.id,t.title,t.assignee_user_id,t.created_by,t.status,t.due_at,t.row_version FROM crm.task_item t WHERE t.tenant_id=? AND t.id=? AND "+TaskTimingEngine.calendarVisibility(true),
            (rs,n)->map(rs),tenant,id,user,user,user);
        if(rows.isEmpty())throw new SecurityException("TASK_NOT_ACCESSIBLE");
        return rows.getFirst();
    }

    @Transactional
    public List<Task> managerList(VerifiedActor actor,UUID tenant,UUID assignee,TaskState state,
                                  Instant dueFrom,Instant dueBefore,int limit,int offset) {
        hierarchy.requireManagementScope(actor,tenant);
        UUID user=actor.userId();
        if(limit<1||limit>100||offset<0||offset>100000||
            (dueFrom!=null&&dueBefore!=null&&!dueFrom.isBefore(dueBefore)))
            throw new IllegalArgumentException("TASK_PAGE_INVALID");
        String sql="SELECT tenant_id,id,title,assignee_user_id,created_by,status,due_at,row_version FROM crm.task_item t WHERE t.tenant_id=? AND "+TaskTimingEngine.calendarVisibility(true);
        var params=new java.util.ArrayList<Object>();params.add(tenant);params.add(user);params.add(user);params.add(user);
        if(assignee!=null){sql+=" AND assignee_user_id=?";params.add(assignee);}
        if(state!=null){sql+=" AND status=?";params.add(state.name());}
        if(dueFrom!=null){sql+=" AND due_at>=?";params.add(java.sql.Timestamp.from(dueFrom));}
        if(dueBefore!=null){sql+=" AND due_at<?";params.add(java.sql.Timestamp.from(dueBefore));}
        sql+=" ORDER BY due_at ASC NULLS LAST,id ASC LIMIT ? OFFSET ?";
        params.add(limit);params.add(offset);
        return jdbc.query(sql,(rs,n)->map(rs),params.toArray());
    }

    @Transactional
    public List<Event> managerHistory(VerifiedActor actor,UUID tenant,UUID id,int limit) {
        hierarchy.requireManagementScope(actor,tenant);
        UUID user=actor.userId();
        if(id==null||limit<1||limit>100)throw new IllegalArgumentException("TASK_HISTORY_LIMIT_INVALID");
        // Same statement gates event disclosure on the current task assignment.
        // LEFT JOIN preserves an admitted task with no events.
        var rows=jdbc.query("""
            SELECT e.id,e.task_id,e.actor_user_id,e.action_code,e.from_state,e.to_state,
                   e.previous_version,e.new_version,e.occurred_at,
                   e.previous_assignee_user_id,e.next_assignee_user_id,e.previous_due_at,e.next_due_at,e.reason_code
            FROM crm.task_item t LEFT JOIN crm.task_event e ON e.tenant_id=t.tenant_id AND e.task_id=t.id
            WHERE t.tenant_id=? AND t.id=? AND
            """+TaskTimingEngine.calendarVisibility(true)+" ORDER BY e.new_version DESC LIMIT ?",
            (rs,n)->rs.getObject(1)==null?null:new Event(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getString(4),
                rs.getString(5)==null?null:TaskState.valueOf(rs.getString(5)),TaskState.valueOf(rs.getString(6)),
                rs.getObject(7)==null?null:rs.getLong(7),rs.getLong(8),rs.getTimestamp(9).toInstant(),
                rs.getObject(10,UUID.class),rs.getObject(11,UUID.class),
                rs.getTimestamp(12)==null?null:rs.getTimestamp(12).toInstant(),
                rs.getTimestamp(13)==null?null:rs.getTimestamp(13).toInstant(),rs.getString(14)),tenant,id,user,user,user,limit);
        if(rows.isEmpty())throw new SecurityException("TASK_NOT_ACCESSIBLE");
        return rows.stream().filter(java.util.Objects::nonNull).toList();
    }

    private void lockRequestStripe(String requestKey) {
        if(requestKey==null||!requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("TASK_REQUEST_KEY_INVALID");
        int bucket=Math.floorMod(Arrays.hashCode(
            sha(requestKey).getBytes(StandardCharsets.UTF_8)),32);
        Integer locked=jdbc.queryForObject("""
            SELECT bucket FROM crm.task_request_lock WHERE bucket=? FOR UPDATE
            """,Integer.class,bucket);
        if(locked==null||locked!=bucket)
            throw new IllegalStateException("TASK_REQUEST_LOCK_MISSING");
    }

    private Task loadReplayed(UUID tenant,UUID actor,UUID taskId,
                              String requestKey,String fingerprint) {
        CommandReceipt receipt=jdbc.query("""
            SELECT task_id,request_sha256,new_version FROM crm.task_event
            WHERE tenant_id=? AND actor_user_id=? AND request_key=?
            """,rs->rs.next()?new CommandReceipt(rs.getObject(1,UUID.class),
                rs.getString(2),rs.getLong(3)):null,tenant,actor,requestKey);
        if(receipt==null)return null;
        if(!taskId.equals(receipt.taskId())||!fingerprint.equals(receipt.fingerprint()))
            throw new TaskConflictException("TASK_REQUEST_REPLAY_CONFLICT");
        Task current=load(tenant,taskId);
        if(current.version()!=receipt.version())
            throw new TaskConflictException("TASK_RECEIPT_SUPERSEDED");
        return current;
    }

    private Task lockTask(UUID tenant,UUID id,long version) {
        if(version<0)throw new IllegalArgumentException("TASK_VERSION_INVALID");
        Task task=lockTaskCurrent(tenant,id);
        if(task.version()!=version)throw new TaskConflictException("TASK_STALE_VERSION");
        return task;
    }

    private Task lockTaskCurrent(UUID tenant,UUID id) {
        if(id==null)throw new IllegalArgumentException("TASK_ID_REQUIRED");
        // PostgreSQL READ COMMITTED returns the current locked row, including
        // after a wait on a concurrent updater. The lock protects this exact
        // version until the transaction ends. Keep H2's existing protocol.
        if(postgres){
            var rows=jdbc.query("""
                SELECT tenant_id,id,title,assignee_user_id,created_by,status,due_at,row_version
                FROM crm.task_item WHERE tenant_id=? AND id=? FOR UPDATE
                """,(rs,n)->map(rs),tenant,id);
            if(rows.isEmpty())throw new SecurityException("TASK_NOT_ACCESSIBLE");
            return rows.getFirst();
        }
        List<UUID> ids=jdbc.query("""
            SELECT id FROM crm.task_item WHERE tenant_id=? AND id=? FOR UPDATE
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,id);
        if(ids.isEmpty())throw new SecurityException("TASK_NOT_ACCESSIBLE");
        return load(tenant,id);
    }

    private Task load(UUID tenant,UUID id) {
        if(id==null)throw new IllegalArgumentException("TASK_ID_REQUIRED");
        var tasks=jdbc.query("""
            SELECT tenant_id,id,title,assignee_user_id,created_by,status,due_at,row_version
            FROM crm.task_item WHERE tenant_id=? AND id=?
            """,(rs,n)->map(rs),tenant,id);
        if(tasks.isEmpty())throw new SecurityException("TASK_NOT_ACCESSIBLE");
        return tasks.getFirst();
    }

    private static Task map(java.sql.ResultSet rs)throws java.sql.SQLException {
        Timestamp due=rs.getTimestamp("due_at");
        return new Task(rs.getObject("tenant_id",UUID.class),rs.getObject("id",UUID.class),
                rs.getString("title"),rs.getObject("assignee_user_id",UUID.class),
                rs.getObject("created_by",UUID.class),
                TaskState.valueOf(rs.getString("status")),
                due==null?null:due.toInstant(),rs.getLong("row_version"));
    }

    private void requireMember(UUID tenant,UUID user) {
        // An account suspension UPDATE must wait until this command commits.
        String accountStatus=jdbc.query(assigneeAccountLockSql,rs->
            rs.next()?rs.getString(1):null,user);
        if(!"ACTIVE".equals(accountStatus))
            throw new SecurityException("TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
        String state=jdbc.query("""
            SELECT m.status FROM public.iam_workspace w
            JOIN public.iam_org_membership m
              ON m.organization_id=w.organization_id AND m.user_id=?
            JOIN public.iam_user_account a
              ON a.id=m.user_id AND a.status='ACTIVE'
            WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
            """,rs->rs.next()?rs.getString(1):null,user,tenant);
        if(!"ACTIVE".equals(state))
            throw new SecurityException("TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
    }

    private void update(UUID tenant,UUID id,long version,String column,Object value) {
        if(!List.of("status","assignee_user_id").contains(column))
            throw new IllegalArgumentException("TASK_UPDATE_FIELD_INVALID");
        int n=jdbc.update("UPDATE crm.task_item SET "+column+
            "=?,row_version=row_version+1,updated_at=? WHERE tenant_id=? AND id=? AND row_version=?",
            value,Timestamp.from(clock.instant()),tenant,id,version);
        if(n!=1)throw new TaskConflictException("TASK_CONCURRENT_MODIFICATION");
    }

    private void event(UUID tenant,UUID id,UUID user,String action,
                       TaskState before,TaskState after,Long version,long next,
                       UUID previousAssignee,UUID nextAssignee) {
        event(tenant,id,user,action,before,after,version,next,
              previousAssignee,nextAssignee,null,null);
    }

    private void event(UUID tenant,UUID id,UUID user,String action,
                       TaskState before,TaskState after,Long version,long next,
                       UUID previousAssignee,UUID nextAssignee,
                       String requestKey,String fingerprint) {
        jdbc.update("""
            INSERT INTO crm.task_event
              (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,
               previous_version,new_version,occurred_at,
               previous_assignee_user_id,next_assignee_user_id,request_key,request_sha256)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),id,user,action,
            before==null?null:before.name(),after.name(),version,next,
            Timestamp.from(clock.instant()),previousAssignee,nextAssignee,
            requestKey,fingerprint);
        refreshProjection(tenant,id,next);
    }

    private static String sha(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch(NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
}

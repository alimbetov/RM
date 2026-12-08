package kz.rm.tasks;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * RM-TASK-01B: scoped linkage, not a duplicate task aggregate.
 * Caller must hold both TASK_MANAGE and CRM_READ in the same tenant.
 */
@Service
public class TaskCrmFollowupService {
    public record Link(UUID tenantId, UUID taskId, UUID interactionId,
                       UUID createdBy, Instant linkedAt) {}

    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TaskService tasks;
    private final Clock clock;

    public TaskCrmFollowupService(JdbcTemplate jdbc,TenantAuthorization authorization,
                                  TaskService tasks,Clock clock) {
        this.jdbc=jdbc;
        this.authorization=authorization;
        this.tasks=tasks;
        this.clock=clock;
    }

    /**
     * CRM row is locked before creating the task. A concurrent CRM cancellation
     * cannot commit between verifying OPEN and linking the task.
     */
    @Transactional
    public TaskService.Task create(VerifiedActor actor,UUID tenant,UUID interactionId,
                                   String approvedTitle,UUID assignee,Instant dueAt,
                                   String requestKey) {
        if(actor==null||tenant==null||interactionId==null)
            throw new IllegalArgumentException("TASK_CRM_LINK_INVALID");
        tasks.requireCreationScope(actor,tenant,assignee);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_READ);
        // A committed linked task must remain recoverable with its original
        // request key even when the CRM interaction subsequently becomes terminal.
        // TaskService.create rechecks actor authority and validates the full
        // creation fingerprint before returning any replay result.
        Link previousByKey=findByCreationKey(tenant,actor.userId(),requestKey);
        if(previousByKey!=null) {
            if(!previousByKey.interactionId().equals(interactionId))
                throw new TaskConflictException("TASK_CRM_LINK_REPLAY_CONFLICT");
            return tasks.create(actor,tenant,approvedTitle,assignee,dueAt,requestKey);
        }
        List<UUID> locked=jdbc.query("""
            SELECT i.id FROM crm.customer_interaction i
            JOIN crm.customer c ON c.tenant_id=i.tenant_id AND c.id=i.customer_id
            WHERE i.tenant_id=? AND i.id=? AND i.status='OPEN' AND c.status='ACTIVE'
            FOR UPDATE
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,interactionId);
        if(locked.isEmpty()) {
            // The initial lookup may have preceded a concurrent creation commit.
            // In READ COMMITTED the source-lock statement may then observe a
            // cancelled source. Recheck the committed link before denying replay.
            Link committed=findByCreationKey(tenant,actor.userId(),requestKey);
            if(committed!=null) {
                if(!committed.interactionId().equals(interactionId))
                    throw new TaskConflictException("TASK_CRM_LINK_REPLAY_CONFLICT");
                return tasks.create(actor,tenant,approvedTitle,assignee,dueAt,requestKey);
            }
            throw new TaskConflictException("TASK_CRM_INTERACTION_NOT_ACTIVE");
        }

        // Calls another proxied service, sharing the ambient transaction.
        TaskService.Task task=tasks.create(actor,tenant,approvedTitle,assignee,dueAt,requestKey);
        Link previous=loadLink(tenant,task.id());
        if(previous!=null) {
            if(!previous.interactionId().equals(interactionId))
                throw new TaskConflictException("TASK_CRM_LINK_REPLAY_CONFLICT");
            return task;
        }
        jdbc.update("""
            INSERT INTO crm.task_crm_followup
              (tenant_id,task_id,interaction_id,created_by,linked_at)
            VALUES (?,?,?,?,?)
            """,tenant,task.id(),interactionId,actor.userId(),Timestamp.from(clock.instant()));
        return task;
    }

    @Transactional
    public Link getMine(VerifiedActor actor,UUID tenant,UUID taskId) {
        if(actor==null||tenant==null)
            throw new SecurityException("TASK_CRM_VERIFIED_ACTOR_REQUIRED");
        // If a TASK_READ principal cannot inspect the task, it cannot obtain
        // its customer reference, even if it otherwise has CRM_READ.
        tasks.getMine(actor,tenant,taskId);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_READ);
        Link link=loadLink(tenant,taskId);
        if(link==null)throw new IllegalArgumentException("TASK_CRM_LINK_NOT_FOUND");
        return link;
    }

    private Link findByCreationKey(UUID tenant,UUID actorId,String requestKey) {
        return jdbc.query("""
            SELECT l.tenant_id,l.task_id,l.interaction_id,l.created_by,l.linked_at
            FROM crm.task_item t JOIN crm.task_crm_followup l
              ON l.tenant_id=t.tenant_id AND l.task_id=t.id
            WHERE t.tenant_id=? AND t.created_request_key=?
              AND t.created_by=?
            """,rs->rs.next()?new Link(rs.getObject(1,UUID.class),
                 rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                 rs.getObject(4,UUID.class),rs.getTimestamp(5).toInstant()):null,
            tenant,requestKey,actorId);
    }

    private Link loadLink(UUID tenant,UUID taskId) {
        List<Link> rows=jdbc.query("""
            SELECT tenant_id,task_id,interaction_id,created_by,linked_at
            FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=?
            """,(rs,n)->new Link(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),
                rs.getTimestamp(5).toInstant()),tenant,taskId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public record CustomerTask(UUID taskId,UUID interactionId,TaskState state,Instant dueAt,
                               long rowVersion,Instant linkedAt){}
    public record CustomerTaskPage(List<CustomerTask> items,UUID nextAfterTaskId){}
    /** Personal visibility only, matching TaskService.getMine; never tenant-wide task disclosure. */
    @Transactional
    public CustomerTaskPage listCustomerMine(VerifiedActor actor,UUID tenant,UUID customer,int limit,UUID after){
        if(actor==null||tenant==null)throw new SecurityException("TASK_CRM_VERIFIED_ACTOR_REQUIRED");
        UUID user=actor.userId();
        authorization.requireForCommand(user,tenant,DomainPermission.CRM_READ);
        authorization.requireForCommand(user,tenant,DomainPermission.TASK_READ);
        if(customer==null||limit<1||limit>100)throw new IllegalArgumentException("Invalid customer task page");
        String sql="""
            SELECT t.id,l.interaction_id,t.status,t.due_at,t.row_version,l.linked_at
            FROM crm.task_crm_followup l
            JOIN crm.customer_interaction i ON i.tenant_id=l.tenant_id AND i.id=l.interaction_id
            JOIN crm.task_item t ON t.tenant_id=l.tenant_id AND t.id=l.task_id
            WHERE l.tenant_id=? AND i.customer_id=? AND (t.created_by=? OR t.assignee_user_id=?)
            """+(after==null?"":" AND t.id>?")+" ORDER BY t.id LIMIT ?";
        var args=new java.util.ArrayList<Object>(List.of(tenant,customer,user,user));
        if(after!=null)args.add(after);
        args.add(limit+1);
        var rows=jdbc.query(sql,(rs,n)->{
            Timestamp due=rs.getTimestamp(4);
            return new CustomerTask(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                TaskState.valueOf(rs.getString(3)),due==null?null:due.toInstant(),rs.getLong(5),rs.getTimestamp(6).toInstant());
        },args.toArray());
        var items=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        return new CustomerTaskPage(items,rows.size()>limit?items.getLast().taskId():null);
    }
}

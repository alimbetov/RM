package kz.rm.tasks;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessApiAudit;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping(ApiRoutes.TASK_MANAGER)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskManagementController {
    private final NativeSessionService sessions;
    private final TaskService tasks;
    private final TaskCalendarQueryService calendar;
    public TaskManagementController(NativeSessionService sessions,TaskService tasks,TaskCalendarQueryService calendar) {
        this.sessions=sessions;
        this.tasks=tasks;
        this.calendar=calendar;
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-001"})
    @GetMapping("/calendar")
    public TaskCalendarHttpPage calendar(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,
            @RequestParam(required=false) TaskCalendarQueryService.Perspective perspective,
            @RequestParam(required=false) Set<TaskState> states,
            @RequestParam(required=false) Set<TaskTimingSnapshot.Timeliness> timeliness,
            @RequestParam(required=false) TaskCalendarQueryService.DateBasis dateBasis,
            @RequestParam(required=false) LocalDate dateFrom,@RequestParam(required=false) LocalDate dateTo,
            @RequestParam(defaultValue="UTC") @Size(max=80) String zone,
            @RequestParam(defaultValue="false") boolean undated,
            @RequestParam(required=false) Instant afterDate,@RequestParam(required=false) UUID afterTaskId){
        return TaskCalendarHttpPage.from(sessions.withActor(NativeSessionCookie.require(request),a->calendar.listManagedAfter(a,tenantId,
            new TaskCalendarQueryService.Filter(perspective,states,timeliness,dateBasis,dateFrom,dateTo,zone,undated),
            limit,afterDate,afterTaskId)));
    }

    public record OverdueItem(UUID taskId, TaskState state, Instant dueAt, long sourceVersion,
                              TaskOverdueQueryService.Severity severity) {}
    public record OverdueCursor(Instant afterDueAt, UUID afterTaskId) {}
    public record OverduePage(Instant evaluatedAt, List<OverdueItem> items, OverdueCursor nextCursor) {}

    @BusinessApiAudit(status=BusinessApiAudit.Status.SOURCE_REVIEWED)
    @GetMapping("/overdue")
    public OverduePage overdue(HttpServletRequest request, @PathVariable UUID tenantId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam LocalDate dateFrom, @RequestParam LocalDate dateTo,
            @RequestParam(defaultValue = "UTC") @Size(max = 80) String zone,
            @RequestParam(required = false) Instant afterDueAt,
            @RequestParam(required = false) UUID afterTaskId) {
        if ((afterDueAt == null) != (afterTaskId == null))
            throw new IllegalArgumentException("Incomplete overdue cursor");
        var filter = new TaskCalendarQueryService.Filter(null, null,
                Set.of(TaskTimingSnapshot.Timeliness.OVERDUE), TaskCalendarQueryService.DateBasis.DUE,
                dateFrom, dateTo, zone, false);
        var page = sessions.withActor(NativeSessionCookie.require(request),
                actor -> calendar.listManagedAfter(actor, tenantId, filter, limit, afterDueAt, afterTaskId));
        var items = page.items().stream().map(item -> {
            var timing = item.timing();
            return new OverdueItem(timing.taskId(), timing.state(), timing.effectiveDueAt(),
                    timing.sourceVersion(), timing.overdueSeverity());
        }).toList();
        var next = page.nextCursor();
        return new OverduePage(page.evaluatedAt(), items,
                next == null ? null : new OverdueCursor(next.lastDate(), next.lastTaskId()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.SOURCE_REVIEWED)
    @GetMapping
    public List<TaskService.Task> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID assigneeUserId,@RequestParam(required=false) TaskState state,@RequestParam(required=false) Instant dueFrom,@RequestParam(required=false) Instant dueBefore,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(defaultValue="0") @Min(0) @Max(100000) int offset) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerList(a,tenantId,assigneeUserId,state,dueFrom,dueBefore,limit,offset));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.SOURCE_REVIEWED)
    @GetMapping(ApiRoutes.TASK_DETAIL)
    public TaskService.Task get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerDetail(a,tenantId,taskId));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.SOURCE_REVIEWED)
    @GetMapping("/{taskId}/history")
    public List<TaskService.Event> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerHistory(a,tenantId,taskId,limit));
    }

}

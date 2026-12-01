package kz.rm.tasks;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/tasks")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskReadModelController {
    private final NativeSessionService sessions;
    private final TaskCrmFollowupService followups;
    private final TaskTimingQueryService timing;
    private final TaskOverdueQueryService overdue;
    private final TaskCalendarQueryService calendar;
    public TaskReadModelController(NativeSessionService sessions,TaskCrmFollowupService followups,TaskTimingQueryService timing,TaskOverdueQueryService overdue,TaskCalendarQueryService calendar) {
        this.sessions=sessions;
        this.followups=followups;
        this.timing=timing;
        this.overdue=overdue;
        this.calendar=calendar;
    }

    @GetMapping("/{taskId}/crm-link")
    public TaskCrmFollowupService.Link link(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->followups.getMine(a,tenantId,taskId));
    }

    @GetMapping("/{taskId}/timing")
    public TaskTimingQueryService.Result timing(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->timing.getMine(a,tenantId,taskId));
    }

    @GetMapping("/overdue")
    public TaskOverdueQueryService.OverdueSignalPage overdue(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(required=false) Instant afterDueAt,@RequestParam(required=false) UUID afterTaskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->overdue.listMine(a,tenantId,limit,overdueCursor(a.userId(),tenantId,limit,afterDueAt,afterTaskId)));
    }

    @GetMapping("/calendar")
    public TaskCalendarQueryService.Page calendar(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(required=false) TaskCalendarQueryService.Perspective perspective,@RequestParam(required=false) Set<TaskState> states,@RequestParam(required=false) Set<TaskTimingSnapshot.Timeliness> timeliness,@RequestParam(required=false) TaskCalendarQueryService.DateBasis dateBasis,@RequestParam(required=false) LocalDate dateFrom,@RequestParam(required=false) LocalDate dateTo,@RequestParam(defaultValue="UTC") @Size(max=80) String zone,@RequestParam(defaultValue="false") boolean undated,@RequestParam(required=false) Instant afterDate,@RequestParam(required=false) UUID afterTaskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->calendar.listMineAfter(a,tenantId,new TaskCalendarQueryService.Filter(perspective,states,timeliness,dateBasis,dateFrom,dateTo,zone,undated),limit,afterDate,afterTaskId));
    }

    private static TaskOverdueQueryService.OverdueCursor overdueCursor(UUID actor,UUID tenant,int limit,Instant due,UUID task){
        if((due==null)!=(task==null))throw new IllegalArgumentException("Incomplete cursor");
        return task==null?null:new TaskOverdueQueryService.OverdueCursor(tenant,actor,limit,due,task);
    }
}

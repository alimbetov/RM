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
import java.time.*;
import java.util.*;

@RestController
@RequestMapping(ApiRoutes.TASKS)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskController {
    private final NativeSessionService sessions;
    private final TaskService tasks;
    public TaskController(NativeSessionService sessions,TaskService tasks) {
        this.sessions=sessions;
        this.tasks=tasks;
    }
    public record Create(@NotBlank @Size(max=180) String title,@NotNull UUID assigneeUserId,@NotNull Instant dueAt,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Assign(@NotNull UUID assigneeUserId,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Reschedule(@NotNull Instant dueAt,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping
    public TaskService.Task create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.assigneeUserId()),a->tasks.create(a,tenantId,body.title(),body.assigneeUserId(),body.dueAt(),body.requestKey()));
    }

    @GetMapping
    public List<TaskService.Task> mine(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) TaskState state,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(defaultValue="0") @Min(0) @Max(100000) int offset) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.listMine(a,tenantId,state,limit,offset));
    }

    @GetMapping(ApiRoutes.TASK_DETAIL)
    public TaskService.Task get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.getMine(a,tenantId,taskId));
    }

    @GetMapping("/{taskId}/history")
    public List<TaskService.Event> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.historyMine(a,tenantId,taskId,limit));
    }

    @GetMapping("/manager/queue")
    public TaskService.QueuePage queue(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(required=false) UUID afterId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.scopedManagerQueue(a,tenantId,limit,afterId));
    }

    @PutMapping("/{taskId}/assignee")
    public TaskService.Task assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Assign body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.assigneeUserId()),a->tasks.assignForRecovery(a,tenantId,taskId,body.assigneeUserId(),body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PutMapping("/{taskId}/due-at")
    public TaskService.Task reschedule(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Reschedule body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.reschedule(a,tenantId,taskId,body.dueAt(),body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/start")
    public TaskService.Task start(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.start(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/block")
    public TaskService.Task block(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.block(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/resume")
    public TaskService.Task resume(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.resume(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/complete")
    public TaskService.Task complete(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.complete(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/cancel")
    public TaskService.Task cancel(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.cancel(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

    @BusinessApiAudit(status=BusinessApiAudit.Status.NEEDS_REWORK, findings={"FE-RAD-002"})
    @PostMapping("/{taskId}/archive")
    public TaskService.Task archive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.archive(a,tenantId,taskId,body.expectedVersion(),body.requestKey()));
    }

}

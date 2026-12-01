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
@RequestMapping("/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskCrmController {
    private final NativeSessionService sessions;
    private final TaskCrmFollowupService followups;
    private final TaskCrmReconciliationService reconciliation;
    public TaskCrmController(NativeSessionService sessions,TaskCrmFollowupService followups,TaskCrmReconciliationService reconciliation) {
        this.sessions=sessions;
        this.followups=followups;
        this.reconciliation=reconciliation;
    }
    public record Create(@NotBlank @Size(max=180) String title,@NotNull UUID assigneeUserId,@NotNull Instant dueAt,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping
    public TaskService.Task create(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID interactionId,@Valid @RequestBody Create body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.assigneeUserId()),a->followups.create(a,tenantId,interactionId,body.title(),body.assigneeUserId(),body.dueAt(),body.requestKey()));
    }

    @GetMapping("/pending-reconciliation")
    public TaskCrmReconciliationService.PendingPage pending(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID interactionId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(required=false) UUID afterTaskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.pendingPage(a,tenantId,interactionId,afterTaskId,limit));
    }

    @PostMapping("/{taskId}/reconcile-cancelled")
    public TaskService.Task reconcile(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID interactionId,@PathVariable UUID taskId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.reconcileCancelled(a,tenantId,interactionId,taskId,body.expectedVersion(),body.requestKey()));
    }

}

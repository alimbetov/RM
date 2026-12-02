package kz.rm.tasks;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/iam/responsibility/tasks")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskResponsibilityController {
    private final NativeSessionService sessions;
    private final TaskService tasks;
    public TaskResponsibilityController(NativeSessionService sessions,TaskService tasks){
        this.sessions=sessions;this.tasks=tasks;
    }
    public record Stop(@NotNull UUID expectedAssigneeUserId,@NotNull @PositiveOrZero Long expectedVersion,
                       @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey){}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion,
                          @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey){}
    public record Assign(@NotNull UUID assigneeUserId,@NotNull @PositiveOrZero Long expectedVersion,
                         @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey){}
    @GetMapping
    public TaskService.QueuePage unavailable(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) UUID assigneeUserId,@RequestParam(required=false) UUID afterId,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int limit){
        return sessions.withActor(NativeSessionCookie.require(request),
                a->tasks.ownerUnavailableAssigneeTasks(a,tenantId,assigneeUserId,limit,afterId));
    }
    @PostMapping("/{taskId}/stop")
    public TaskService.Task stop(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Stop body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.expectedAssigneeUserId()),
                a->tasks.stopUnavailableAssigneeWork(a,tenantId,taskId,body.expectedAssigneeUserId(),body.expectedVersion(),body.requestKey()));
    }
    @PostMapping("/{taskId}/requeue")
    public TaskService.Task requeue(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Version body){
        String token=NativeSessionCookie.require(request);
        UUID observed=tasks.recoveryAssigneeHint(tenantId,taskId);
        return sessions.withActorAndAccounts(token,observed==null?Set.of():Set.of(observed),
                a->tasks.ownerRequeueForRecovery(a,tenantId,taskId,body.expectedVersion(),body.requestKey(),observed));
    }
    @PutMapping("/{taskId}/assignee")
    public TaskService.Task assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@Valid @RequestBody Assign body){
        String token=NativeSessionCookie.require(request);
        UUID observed=tasks.recoveryAssigneeHint(tenantId,taskId);
        var participants=new java.util.HashSet<UUID>();
        participants.add(body.assigneeUserId());
        if(observed!=null)participants.add(observed);
        return sessions.withActorAndAccounts(token,participants,
                a->tasks.ownerAssignForRecovery(a,tenantId,taskId,body.assigneeUserId(),body.expectedVersion(),body.requestKey(),observed));
    }
}

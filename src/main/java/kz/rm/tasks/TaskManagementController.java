package kz.rm.tasks;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/tasks/manager")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class TaskManagementController {
    private final NativeSessionService sessions;
    private final TaskService tasks;
    public TaskManagementController(NativeSessionService sessions,TaskService tasks) {
        this.sessions=sessions;
        this.tasks=tasks;
    }

    @GetMapping
    public List<TaskService.Task> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID assigneeUserId,@RequestParam(required=false) TaskState state,@RequestParam(required=false) Instant dueFrom,@RequestParam(required=false) Instant dueBefore,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(defaultValue="0") @Min(0) @Max(100000) int offset) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerList(a,tenantId,assigneeUserId,state,dueFrom,dueBefore,limit,offset));
    }

    @GetMapping("/{taskId}")
    public TaskService.Task get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerDetail(a,tenantId,taskId));
    }

    @GetMapping("/{taskId}/history")
    public List<TaskService.Event> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID taskId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->tasks.managerHistory(a,tenantId,taskId,limit));
    }

}

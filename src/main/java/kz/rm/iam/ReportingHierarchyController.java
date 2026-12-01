package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/employees/{userId}/manager")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class ReportingHierarchyController {
    private final NativeSessionService sessions;
    private final ReportingHierarchyService hierarchy;
    public ReportingHierarchyController(NativeSessionService sessions,ReportingHierarchyService hierarchy){
        this.sessions=sessions;this.hierarchy=hierarchy;
    }
    public record Assignment(@NotNull UUID managerUserId,@NotNull @PositiveOrZero Long expectedVersion){}
    @GetMapping
    public ReportingHierarchyService.Line get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        return sessions.withActor(NativeSessionCookie.require(request),a->hierarchy.get(a,tenantId,userId));
    }
    @PutMapping
    public ReportingHierarchyService.Line assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId,
            @Valid @RequestBody Assignment body){
        if(userId.equals(body.managerUserId()))throw new IllegalArgumentException("REPORTING_INVALID_INPUT");
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId,body.managerUserId()),
            a->hierarchy.setManager(a,tenantId,userId,body.managerUserId(),body.expectedVersion()));
    }
    @DeleteMapping
    public ReportingHierarchyService.Line remove(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId,
            @RequestParam @PositiveOrZero long expectedVersion){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),
            a->hierarchy.setManager(a,tenantId,userId,null,expectedVersion));
    }
}

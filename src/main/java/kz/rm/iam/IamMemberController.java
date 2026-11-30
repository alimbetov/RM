package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import java.util.Set;
import java.util.List;

/** Qualification-only HTTP adapter. All authority remains in existing services. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/iam")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamMemberController {
    private final NativeSessionService sessions;
    private final MyAccessService access;
    private final TenantMemberEnrollmentService members;
    private final TenantAccessStatusService status;
    public IamMemberController(NativeSessionService sessions, MyAccessService access, TenantMemberEnrollmentService members, TenantAccessStatusService status) {
        this.sessions=sessions;
        this.access=access;
        this.members=members;
        this.status=status;
    }

    public record InviteRequest(@NotNull UUID userId) {}
    @GetMapping("/me/access")
    public MyAccessService.EffectiveAccess effective(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->access.myEffectiveAccess(a,tenantId));
    }
    @GetMapping("/me/roles")
    public List<String> ownRoles(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->access.myFunctionalRoles(a,tenantId));
    }
    @GetMapping("/members")
    public List<TenantMemberEnrollmentService.Member> list(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->members.list(a,tenantId));
    }
    @PostMapping("/invitations")
    public TenantMemberEnrollmentService.Member invite(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody InviteRequest body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.userId()),a->members.invite(a,tenantId,body.userId()));
    }
    @PostMapping("/invitations/accept")
    public TenantMemberEnrollmentService.Member accept(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->members.accept(a,tenantId));
    }
    @PostMapping("/members/{userId}/suspend")
    public ResponseEntity<Void> suspend(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{status.suspendMember(a,tenantId,userId);return null;});
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/members/{userId}/restore")
    public ResponseEntity<Void> restore(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{status.restoreMember(a,tenantId,userId);return null;});
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/suspend")
    public ResponseEntity<Void> suspendTenant(HttpServletRequest request,@PathVariable UUID tenantId){
        sessions.withActor(NativeSessionCookie.require(request),a->{status.suspendTenant(a,tenantId);return null;});
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/restore")
    public ResponseEntity<Void> restoreTenant(HttpServletRequest request,@PathVariable UUID tenantId){
        sessions.withActor(NativeSessionCookie.require(request),a->{status.restoreTenant(a,tenantId);return null;});
        return ResponseEntity.noContent().build();
    }
}

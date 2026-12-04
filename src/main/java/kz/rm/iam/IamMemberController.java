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
    private final TenantEmployeeSeparationService separation;
    private final EmployeeResponsibilityRecoveryService recovery;
    public IamMemberController(NativeSessionService sessions, MyAccessService access, TenantMemberEnrollmentService members, TenantAccessStatusService status,TenantEmployeeSeparationService separation,EmployeeResponsibilityRecoveryService recovery) {
        this.sessions=sessions;
        this.access=access;
        this.members=members;
        this.status=status;
        this.separation=separation;
        this.recovery=recovery;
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
    public record InvitationDecision(@NotNull @Positive Long generation,
                                     @NotNull @PositiveOrZero Long expectedVersion){}
    public record Cancellation(@NotNull UUID userId,@NotNull @Positive Long generation,
                               @NotNull @PositiveOrZero Long expectedVersion,
                               @NotNull @PositiveOrZero Long membershipVersion){}
    public record Separation(@NotNull @PositiveOrZero Long expectedVersion){}
    @PostMapping("/invitations/versioned")
    public TenantMemberEnrollmentService.Invitation inviteVersioned(HttpServletRequest request,@PathVariable UUID tenantId,
            @Valid @RequestBody InviteRequest body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.userId()),
            a->members.inviteVersioned(a,tenantId,body.userId()));
    }
    @PostMapping("/invitations/{invitationId}/accept")
    public TenantMemberEnrollmentService.Member acceptVersioned(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID invitationId,@Valid @RequestBody InvitationDecision body){
        return sessions.withActor(NativeSessionCookie.require(request),
            a->members.acceptVersioned(a,tenantId,invitationId,body.generation(),body.expectedVersion()));
    }
    @PostMapping("/invitations/{invitationId}/cancel")
    public TenantEmployeeSeparationService.Receipt cancelVersioned(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID invitationId,@Valid @RequestBody Cancellation body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.userId()),
            a->separation.cancelVersioned(a,tenantId,body.userId(),invitationId,body.generation(),
                body.expectedVersion(),body.membershipVersion()));
    }
    @PostMapping("/members/{userId}/offboard")
    public TenantEmployeeSeparationService.Receipt offboard(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID userId,@Valid @RequestBody Separation body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),
            a->separation.offboard(a,tenantId,userId,body.expectedVersion()));
    }
    public record RehireRequest(@NotNull @PositiveOrZero Long expectedVersion,@NotNull UUID requestId){}
    @PostMapping("/members/{userId}/rehire")
    public TenantMemberEnrollmentService.Invitation rehire(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID userId,@Valid @RequestBody RehireRequest body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),
            a->members.rehire(a,tenantId,userId,body.expectedVersion(),body.requestId()));
    }
    public record PendingResponsibilities(
            @com.fasterxml.jackson.annotation.JsonProperty("CRM") long crm,
            @com.fasterxml.jackson.annotation.JsonProperty("TASKS") long tasks,
            @com.fasterxml.jackson.annotation.JsonProperty("QR") long qr) {}

    public record OffboardingSummary(UUID userId, PendingResponsibilities pending, boolean clear) {}

    @GetMapping("/members/{userId}/offboarding")
    public OffboardingSummary offboarding(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID userId){
        var summary=sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),
            a->recovery.review(a,tenantId,userId));
        var pending=summary.pending();
        return new OffboardingSummary(summary.userId(),new PendingResponsibilities(
            pending.get(EmployeeResponsibilityProbe.Domain.CRM),
            pending.get(EmployeeResponsibilityProbe.Domain.TASKS),
            pending.get(EmployeeResponsibilityProbe.Domain.QR)),summary.clear());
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

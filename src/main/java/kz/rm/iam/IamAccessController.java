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
@RequestMapping("/api/v1/iam/me")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamAccessController {
    private final NativeSessionService sessions;
    private final MyAccessService access;
    private final TenantMemberEnrollmentService members;
    private final SelfServiceTenantOnboardingService onboarding;
    public IamAccessController(NativeSessionService sessions, MyAccessService access, SelfServiceTenantOnboardingService onboarding,TenantMemberEnrollmentService members) {
        this.sessions=sessions;
        this.access=access;
        this.onboarding=onboarding;
        this.members=members;
    }

    @GetMapping("/tenants")
    public List<MyAccessService.Tenant> tenants(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),access::myTenants);
    }
    @GetMapping("/global-roles")
    public List<String> globalRoles(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),access::myGlobalRoles);
    }
    @GetMapping("/invitations")
    public List<MyAccessService.PendingInvitation> invitations(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),access::myPendingInvitations);
    }
    @GetMapping("/invitations/versioned")
    public List<TenantMemberEnrollmentService.Invitation> versionedInvitations(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),members::pendingInvitations);
    }
    @PostMapping("/tenants/{tenantId}/select")
    public MyAccessService.Tenant select(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->onboarding.selectTenant(a,tenantId));
    }
}

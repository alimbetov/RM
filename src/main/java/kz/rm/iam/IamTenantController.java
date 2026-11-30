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
@RequestMapping("/api/v1/iam/me/tenants")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamTenantController {
    private final NativeSessionService sessions;
    private final SelfServiceTenantOnboardingService onboarding;
    public IamTenantController(NativeSessionService sessions, SelfServiceTenantOnboardingService onboarding) {
        this.sessions=sessions;
        this.onboarding=onboarding;
    }

    public record TenantRequest(@NotNull UUID tenantId,@NotBlank @Size(max=300) String legalName,
        @NotBlank @Size(max=200) String displayName,@NotBlank @Pattern(regexp="[A-Z]{2}") String countryCode,
        @NotNull Boolean additional) {}
    @PostMapping
    public SelfServiceTenantOnboardingService.OnboardedTenant create(HttpServletRequest request,@Valid @RequestBody TenantRequest body){
        return sessions.withActor(NativeSessionCookie.require(request),a->body.additional()
            ?onboarding.createAdditionalTenant(a,body.tenantId(),body.legalName(),body.displayName(),body.countryCode())
            :onboarding.createFirstTenant(a,body.tenantId(),body.legalName(),body.displayName(),body.countryCode()));
    }
}

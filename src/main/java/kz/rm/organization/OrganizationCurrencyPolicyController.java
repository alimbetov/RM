package kz.rm.organization;

import kz.rm.validation.RmValidationRules;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Pattern;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

/** Native qualification adapter. Existing owner-only policy remains authoritative. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/organization/currency-policy")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class OrganizationCurrencyPolicyController {
    private final NativeSessionService sessions;
    private final TenantCurrencyPolicyService policy;

    public OrganizationCurrencyPolicyController(NativeSessionService sessions,TenantCurrencyPolicyService policy) {
        this.sessions=sessions;
        this.policy=policy;
    }
    public record Change(@NotNull Boolean enabled,@NotNull @PositiveOrZero Long expectedVersion) {}
    @GetMapping
    public TenantCurrencyPolicyService.Policy get(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->policy.get(a,tenantId));
    }
    @PostMapping("/initialize")
    public TenantCurrencyPolicyService.Policy initialize(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->policy.initialize(a,tenantId));
    }
    @GetMapping("/allowed")
    public List<TenantCurrencyPolicyService.Allowed> allowed(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->policy.listAllowed(a,tenantId));
    }
    @PutMapping("/allowed/{currency}/{purpose}")
    public TenantCurrencyPolicyService.Policy set(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@PathVariable @Pattern(regexp="PURCHASE|ACCOUNTING|INVENTORY_VALUATION|SALES_INTERNAL|PUBLIC_PRICE|PRICING_ANCHOR") String purpose,@Valid @RequestBody Change body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->policy.setCurrencyEnabled(
                a,tenantId,currency,purpose,body.enabled(),body.expectedVersion()));
    }
    @PutMapping("/pricing-anchors/{currency}")
    public TenantCurrencyPolicyService.Policy anchor(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@Valid @RequestBody Change body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->policy.setPricingAnchorEnabled(
                a,tenantId,currency,body.enabled(),body.expectedVersion()));
    }
}

package kz.rm.fx;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Qualification-only adapter; existing services enforce domain authorization. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/fx")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class FxSellerPricingController {
    private final NativeSessionService sessions;
    private final SkuFxSellerApprovalService pricing;
    public FxSellerPricingController(NativeSessionService sessions,SkuFxSellerApprovalService pricing) {
        this.sessions=sessions;
        this.pricing=pricing;
    }

    public record Policy(@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String anchorCurrency,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal anchor,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal buffer,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal markup,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal roundingStep,@NotNull @PositiveOrZero Long expectedPolicyRevision) {}
    public record Guardrail(@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal maxIncrease,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal maxDecrease,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal minPrice,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal maxPrice,@NotNull @Min(0) @Max(365) Integer rateCalendarDays,@NotNull @Min(1) @Max(604800) Integer ttlSeconds,@NotNull @PositiveOrZero Long expectedRevision) {}
    public record Calculate(@NotNull UUID policyId,@NotNull UUID rateId) {}
    public record Decide(@NotNull Boolean approve,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping("/offers/{offerId}/configuration")
    public SkuFxSellerApprovalService.Configuration configuration(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.configuration(a,tenantId,offerId));
    }

    @GetMapping("/offers/{offerId}/calculations")
    public List<SkuFxSellerApprovalService.History> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,
            @RequestParam(required=false) UUID calculationId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.history(a,tenantId,offerId,calculationId,page,size));
    }

    @PutMapping("/offers/{offerId}/policy")
    public SkuFxSellerApprovalService.Policy policy(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Policy body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.configure(a,tenantId,offerId,body.anchorCurrency(),body.anchor(),body.buffer(),body.markup(),body.roundingStep(),body.expectedPolicyRevision()));
    }

    @PutMapping("/offers/{offerId}/guardrails")
    public SkuFxSellerApprovalService.Guardrail guardrails(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Guardrail body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.configureGuardrails(a,tenantId,offerId,body.maxIncrease(),body.maxDecrease(),body.minPrice(),body.maxPrice(),body.rateCalendarDays(),body.ttlSeconds(),body.expectedRevision()));
    }

    @PostMapping("/calculations")
    public SkuFxSellerApprovalService.Calculation calculate(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Calculate body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.calculate(a,tenantId,body.policyId(),body.rateId()));
    }

    @PostMapping("/calculations/{calculationId}/decision")
    public SkuFxSellerApprovalService.Decision decide(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID calculationId,@Valid @RequestBody Decide body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pricing.decide(a,tenantId,calculationId,body.approve(),body.requestKey()));
    }

}

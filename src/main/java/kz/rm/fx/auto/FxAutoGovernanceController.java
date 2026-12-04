package kz.rm.fx.auto;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Qualification-only REST boundary; services own authorization and business rules. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-FX-001"},journeys={"FX_GOVERNANCE_REOPEN","FX_OWNER_STOP"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/fx/auto")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class FxAutoGovernanceController {
    private final NativeSessionService sessions;
    private final FxAutoPolicyEnrollmentService enrollment;
    private final FxAutoDraftApprovalService approvals;
    private final FxAutoConsentRevocationService revocations;
    private final FxAutoPersistentDryRunService simulations;
    private final FxAutoGovernanceQueries queries;
    public FxAutoGovernanceController(NativeSessionService sessions,FxAutoPolicyEnrollmentService enrollment,FxAutoDraftApprovalService approvals,FxAutoConsentRevocationService revocations,FxAutoPersistentDryRunService simulations,FxAutoGovernanceQueries queries) {
        this.sessions=sessions;
        this.enrollment=enrollment;
        this.approvals=approvals;
        this.revocations=revocations;
        this.simulations=simulations;
        this.queries=queries;
    }

    public record Limits(@NotNull @Positive Long rollingSeconds,@NotNull @PositiveOrZero @Digits(integer=4,fraction=4) BigDecimal increasePct,@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=4,fraction=4) BigDecimal decreasePct,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal variationKzt,@NotNull @PositiveOrZero Long publications,@NotNull @Positive Long tenantWindowSeconds,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal tenantDeltaKzt,@NotNull @PositiveOrZero Long tenantCount,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal runDeltaKzt,@NotNull @PositiveOrZero Integer runCount,@NotNull @Min(1) @Max(10000) Integer maxTargets) {
        FxAutoPolicyEnrollmentService.Limits toCommand(){return new FxAutoPolicyEnrollmentService.Limits(rollingSeconds,increasePct,decreasePct,variationKzt,publications,tenantWindowSeconds,tenantDeltaKzt,tenantCount,runDeltaKzt,runCount,maxTargets);}
    }
    public record Target(@NotNull UUID offerId,@NotNull UUID anchorId,@NotNull UUID guardrailId,@NotNull Instant reviewDueAt,@NotBlank @Pattern(regexp="[A-Z0-9_]{1,64}") String unitCode,@NotNull FxAutoPolicyEnrollmentService.TaxBasis taxBasis,UUID commercialContextId) {
        FxAutoPolicyEnrollmentService.Target toCommand(){return new FxAutoPolicyEnrollmentService.Target(offerId,anchorId,guardrailId,reviewDueAt,unitCode,taxBasis,commercialContextId);}
    }
    public record Draft(@NotNull UUID policyId,@NotNull @PositiveOrZero Long expectedRevision,@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,100}") String requestKey,@NotNull @Valid Limits limits,@NotEmpty @Size(max=100) List<@NotNull @Valid Target> targets) {}
    public record Approve(@NotNull UUID revisionId,@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,100}") String requestKey,@NotBlank @Pattern(regexp="[0-9a-f]{64}") String payloadSha256,@NotBlank @Pattern(regexp="[0-9a-f]{64}") String scopeSha256,@NotNull Instant expiresAt) {}
    public record Revoke(@NotNull UUID policyId,@NotNull UUID approvalId,@NotNull @PositiveOrZero Long expectedEpoch) {}
    public record Simulate(@NotNull UUID policyId,@NotNull UUID approvalId,@NotNull @PositiveOrZero Long expectedEpoch,@NotBlank @Pattern(regexp="USD|EUR|CNY") String currency,@NotNull LocalDate validDate,@NotNull UUID sourceSnapshotId,@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,100}") String requestKey) {}

    @GetMapping("/policy-revisions")
    public List<FxAutoGovernanceQueries.Draft> drafts(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.drafts(a,tenantId,page,size));
    }

    @GetMapping("/activations")
    public List<FxAutoGovernanceQueries.Activation> activations(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.activations(a,tenantId,page,size));
    }

    @PostMapping("/policy-revisions")
    public FxAutoPolicyEnrollmentService.Receipt draft(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Draft body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->enrollment.createPolicyRevision(a,tenantId,new FxAutoPolicyEnrollmentService.Command(body.policyId(),body.expectedRevision(),body.requestKey(),body.limits().toCommand(),body.targets().stream().map(Target::toCommand).toList())));
    }

    @PostMapping("/approvals")
    public FxAutoDraftApprovalService.Receipt approve(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Approve body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->approvals.approve(a,tenantId,new FxAutoDraftApprovalService.Command(body.revisionId(),body.requestKey(),body.payloadSha256(),body.scopeSha256(),body.expiresAt())));
    }

    @PostMapping("/revocations")
    public FxAutoConsentRevocationService.Receipt revoke(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Revoke body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->revocations.revoke(a,tenantId,new FxAutoConsentRevocationService.Command(body.policyId(),body.approvalId(),body.expectedEpoch())));
    }

    @PostMapping("/simulations")
    public FxAutoPersistentDryRunService.Receipt simulate(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Simulate body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->simulations.simulate(a,tenantId,new FxAutoPersistentDryRunService.Command(body.policyId(),body.approvalId(),body.expectedEpoch(),body.currency(),body.validDate(),body.sourceSnapshotId(),body.requestKey())));
    }

}

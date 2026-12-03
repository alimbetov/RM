package kz.rm.sales;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/returns")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SellerReturnController {
    private final NativeSessionService sessions;
    private final SalesReturnReviewService reviews;
    private final SalesReturnQueryService queries;
    public SellerReturnController(NativeSessionService sessions,SalesReturnReviewService reviews,SalesReturnQueryService queries) {
        this.sessions=sessions;
        this.reviews=reviews;
        this.queries=queries;
    }
    public record Review(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,39}") String policyVersion,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}") String requestKey) {}

    @GetMapping
    public List<SalesReturnQueryService.Summary> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) SalesReturnState state,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.sellerList(a,tenantId,state,page,size));
    }

    @GetMapping("/{returnId}")
    public SalesReturnQueryService.Detail detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.sellerDetail(a,tenantId,returnId));
    }

    @PostMapping("/{returnId}/review")
    public SalesReturnReviewService.Decision startReview(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId,@Valid @RequestBody Review body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reviews.startReview(a,tenantId,returnId,body.expectedVersion(),body.policyVersion(),body.requestKey()));
    }

    @PostMapping("/{returnId}/approve")
    public SalesReturnReviewService.Decision approve(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId,@Valid @RequestBody Review body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reviews.approve(a,tenantId,returnId,body.expectedVersion(),body.policyVersion(),body.requestKey()));
    }

    @PostMapping("/{returnId}/reject")
    public SalesReturnReviewService.Decision reject(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId,@Valid @RequestBody Review body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reviews.reject(a,tenantId,returnId,body.expectedVersion(),body.policyVersion(),body.requestKey()));
    }

}

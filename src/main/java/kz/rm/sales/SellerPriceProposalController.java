package kz.rm.sales;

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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/price-proposals")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SellerPriceProposalController {
    private final NativeSessionService sessions;
    private final SalesPriceProposalService proposals;
    public SellerPriceProposalController(NativeSessionService sessions,SalesPriceProposalService proposals) {
        this.sessions=sessions;
        this.proposals=proposals;
    }

    public record Respond(@NotNull @PositiveOrZero Long expectedRevision,@NotNull SalesPriceProposalService.Action action,@Positive @Digits(integer=15,fraction=4) BigDecimal newPrice,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping
    public BusinessHttpPage<SalesPriceProposalService.Summary> list(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(proposals.sellerHistory(a,tenantId,page,size)));
    }

    @GetMapping("/{proposalId}")
    public SalesPriceProposalService.Detail get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID proposalId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->proposals.sellerDetail(a,tenantId,proposalId));
    }

    @PostMapping("/{proposalId}/respond")
    public SalesPriceProposalService.Result respond(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID proposalId,@Valid @RequestBody Respond body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->proposals.sellerRespond(a,tenantId,proposalId,body.expectedRevision(),body.action(),body.newPrice(),body.requestKey()));
    }

}

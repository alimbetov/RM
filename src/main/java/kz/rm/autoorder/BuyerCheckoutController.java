package kz.rm.autoorder;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.sales.SalesPriceProposalService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/buyer")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerCheckoutController {
    private final NativeSessionService sessions;
    private final PublishedQrCheckoutService qr;
    private final AutoOrderService orders;
    private final AuthenticatedBuyerOrders reads;
    private final SalesPriceProposalService proposals;
    public BuyerCheckoutController(NativeSessionService sessions,PublishedQrCheckoutService qr,
            AutoOrderService orders,AuthenticatedBuyerOrders reads,SalesPriceProposalService proposals) {
        this.sessions=sessions;this.qr=qr;this.orders=orders;this.reads=reads;this.proposals=proposals;
    }
    public record Checkout(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@NotNull @Min(1) @Max(1000) Integer quantity,@NotNull @PositiveOrZero Long acceptedOfferVersion,
            @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal acceptedUnitPrice,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Quote(@NotNull @Positive Long agreedRevision,@NotNull @Min(1) @Max(1000) Integer quantity,
            @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal agreedUnitPrice,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Proposal(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@NotNull @Min(1) @Max(1000) Integer quantity,
            @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal proposedUnitPrice,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Respond(@NotNull @PositiveOrZero Long expectedRevision,@NotNull SalesPriceProposalService.Action action,
            @Positive @Digits(integer=15,fraction=4) BigDecimal newPrice,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    @GetMapping("/orders")
    public BusinessHttpPage<AutoOrderService.OrderReceipt> history(HttpServletRequest request,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(reads.history(a,page,size)));
    }
    @PostMapping("/checkout/qr")
    public AutoOrderService.CheckoutResult checkout(HttpServletRequest request,@Valid @RequestBody Checkout body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.checkoutVerified(a,body.publicRef(),body.quantity(),
                body.acceptedOfferVersion(),body.acceptedUnitPrice(),body.currency(),body.requestKey()));
    }
    @PostMapping("/tenants/{tenantId}/quotes/{quoteId}/checkout")
    public AutoOrderService.CheckoutResult quote(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID quoteId,@Valid @RequestBody Quote body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->orders.checkoutAcceptedQuote(a,tenantId,quoteId,
                new AutoOrderService.AcceptedQuoteAck(body.agreedRevision(),body.quantity(),body.agreedUnitPrice(),body.currency()),body.requestKey()));
    }
    @GetMapping("/price-proposals")
    public BusinessHttpPage<SalesPriceProposalService.Summary> proposalHistory(HttpServletRequest request,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(proposals.buyerHistory(a,page,size)));
    }
    @PostMapping("/price-proposals")
    public SalesPriceProposalService.Result propose(HttpServletRequest request,@Valid @RequestBody Proposal body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->proposals.submit(a,body.publicRef(),body.quantity(),body.proposedUnitPrice(),body.currency(),body.requestKey()));
    }
    @GetMapping("/tenants/{tenantId}/price-proposals/{proposalId}")
    public SalesPriceProposalService.Detail proposal(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID proposalId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->proposals.buyerDetail(a,tenantId,proposalId));
    }
    @PostMapping("/tenants/{tenantId}/price-proposals/{proposalId}/respond")
    public SalesPriceProposalService.Result respond(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID proposalId,@Valid @RequestBody Respond body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->proposals.buyerRespond(a,tenantId,proposalId,body.expectedRevision(),body.action(),body.newPrice(),body.requestKey()));
    }
}

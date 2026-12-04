package kz.rm.storefront;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Qualification-only REST adapter. Authorization and invariants remain in existing services. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-STO-002","FE-STO-003","FE-STO-004","FE-STO-005"},journeys={"SELLER_OFFER_DISCOVERY"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/storefront/offers")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class StorefrontOfferController {
    private final NativeSessionService sessions;
    private final StorefrontOfferService offers;
    private final PublishedOfferQrService qr;
    public StorefrontOfferController(NativeSessionService sessions,StorefrontOfferService offers,PublishedOfferQrService qr) {
        this.sessions=sessions;
        this.offers=offers;
        this.qr=qr;
    }

    public record Create(@NotNull UUID catalogItemId,@NotBlank @Size(max=240) String title,@NotNull @Digits(integer=15,fraction=4) @Positive BigDecimal amount,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency) {}
    public record Price(@NotBlank @Size(max=240) String title,@NotNull @Digits(integer=15,fraction=4) @Positive BigDecimal amount,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Kzt(@NotNull @Digits(integer=15,fraction=4) @Positive BigDecimal amount,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Context(@NotNull @PositiveOrZero Long expectedOfferVersion,@NotNull @PositiveOrZero Long expectedContextRevision,@NotBlank @Pattern(regexp="[A-Z0-9_]{1,64}") String unitCode,@NotNull StorefrontOfferService.TaxBasis taxBasis) {}
    public record QrCommand(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record QrRevoke(@NotNull @Positive Integer expectedGeneration,
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record QrReissue(@NotNull @Positive Integer expectedGeneration,
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontOfferService.Offer create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.createDisplayDraft(a,tenantId,body.catalogItemId(),body.title(),body.amount(),body.currency()));
    }

    @GetMapping
    public BusinessHttpPage<StorefrontOfferService.Offer> search(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) StorefrontOfferService.State state,
            @RequestParam(required=false) UUID catalogItemId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(
            offers.search(a,tenantId,state,catalogItemId,page,size)));
    }

    @GetMapping("/{offerId}")
    public StorefrontOfferService.Offer get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.get(a,tenantId,offerId));
    }

    @PutMapping("/{offerId}/price")
    public StorefrontOfferService.Offer price(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Price body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.updatePrice(a,tenantId,offerId,body.title(),body.amount(),body.currency(),body.expectedVersion()));
    }

    @PostMapping("/{offerId}/approve-kzt")
    public StorefrontOfferService.Offer approveKzt(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Kzt body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.approveSuggestedKzt(a,tenantId,offerId,body.amount(),body.expectedVersion()));
    }

    @PostMapping("/{offerId}/publish")
    public StorefrontOfferService.Offer publish(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.publish(a,tenantId,offerId,body.expectedVersion()));
    }

    @PostMapping("/{offerId}/pause")
    public StorefrontOfferService.Offer pause(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.pause(a,tenantId,offerId,body.expectedVersion()));
    }

    @PostMapping("/{offerId}/hide")
    public StorefrontOfferService.Offer hide(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.hide(a,tenantId,offerId,body.expectedVersion()));
    }

    @GetMapping("/{offerId}/price-history")
    public List<StorefrontOfferService.PriceRevision> priceHistory(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.priceHistory(a,tenantId,offerId,page,size));
    }

    @GetMapping("/{offerId}/commercial-context")
    public StorefrontOfferService.CommercialContext context(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.requireCommercialContext(a,tenantId,offerId));
    }

    @PutMapping("/{offerId}/commercial-context")
    public StorefrontOfferService.CommercialContext confirmContext(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody Context body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->offers.confirmCommercialContext(a,tenantId,offerId,body.expectedOfferVersion(),body.expectedContextRevision(),body.unitCode(),body.taxBasis()));
    }

    @GetMapping("/{offerId}/qr")
    public PublishedOfferQrService.Reference reprint(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.reprint(a,tenantId,offerId));
    }

    @GetMapping("/{offerId}/qr/status")
    public List<PublishedOfferQrService.Reference> qrStatus(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId){
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.status(a,tenantId,offerId));
    }

    @PostMapping("/{offerId}/qr")
    public PublishedOfferQrService.Reference issue(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody QrCommand body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.issueOrGet(a,tenantId,offerId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{offerId}/qr/revoke")
    public PublishedOfferQrService.Reference revoke(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody QrRevoke body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.revoke(a,tenantId,offerId,body.expectedGeneration(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{offerId}/qr/reissue")
    public PublishedOfferQrService.Reference reissue(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID offerId,@Valid @RequestBody QrReissue body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->qr.reissue(a,tenantId,offerId,body.expectedGeneration(),body.expectedVersion(),body.requestKey()));
    }

}

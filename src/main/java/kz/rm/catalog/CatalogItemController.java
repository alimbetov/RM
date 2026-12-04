package kz.rm.catalog;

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
    findings={"FE-CAT-003"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/catalog/items")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CatalogItemController {
    private final NativeSessionService sessions;
    private final CatalogItemService items;
    private final CatalogQueryService queries;
    public CatalogItemController(NativeSessionService sessions,CatalogItemService items,CatalogQueryService queries) {
        this.sessions=sessions;
        this.items=items;
        this.queries=queries;
    }

    public record Create(@NotBlank @Size(max=80) String sku,@NotNull CatalogItem.Kind kind,@NotBlank @Pattern(regexp="ru|kk|en|zh-Hans") String locale,@NotBlank @Size(max=240) String sourceName,@Size(max=80) String modelCode) {}
    public record Model(@Size(max=80) String modelCode,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Translation(@NotBlank @Pattern(regexp="ru|kk|en|zh-Hans") String locale,@NotBlank @Size(max=240) String name,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Price(@NotNull @Digits(integer=15,fraction=4) @PositiveOrZero BigDecimal amount,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotNull Instant validFrom,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public BusinessHttpPage<CatalogItemService.Item> search(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) CatalogItem.Kind kind,@RequestParam(required=false) CatalogItem.State state,@RequestParam(required=false) @Size(max=80) String sku,@RequestParam(required=false) @Size(max=80) String modelCode,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.search(a,tenantId,kind,state,sku,modelCode,page,size)));
    }

    @GetMapping("/{itemId}")
    public CatalogQueryService.Details get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@RequestParam Instant asOf) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.get(a,tenantId,itemId,asOf));
    }

    @GetMapping("/{itemId}/prices")
    public BusinessHttpPage<CatalogQueryService.Price> prices(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.priceHistory(a,tenantId,itemId,page,size)));
    }

    @GetMapping("/{itemId}/history")
    public List<CatalogQueryService.Event> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@RequestParam(defaultValue="50") @Min(1) @Max(100) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.history(a,tenantId,itemId,limit));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogItemService.Item create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.createDraft(a,tenantId,body.sku(),body.kind(),body.locale(),body.sourceName(),body.modelCode()));
    }

    @PutMapping("/{itemId}/model")
    public CatalogItemService.Item model(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Model body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.updateModelCode(a,tenantId,itemId,body.modelCode(),body.expectedVersion()));
    }

    @PutMapping("/{itemId}/translation")
    public CatalogItemService.Item translation(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Translation body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.upsertTranslation(a,tenantId,itemId,body.locale(),body.name(),body.expectedVersion()));
    }

    @PostMapping("/{itemId}/prices")
    public CatalogItemService.Item price(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Price body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.addPriceRevision(a,tenantId,itemId,body.amount(),body.currency(),body.validFrom(),body.expectedVersion()));
    }

    @PostMapping("/{itemId}/publish")
    public CatalogItemService.Item publish(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.publish(a,tenantId,itemId,body.expectedVersion()));
    }

    @PostMapping("/{itemId}/archive")
    public CatalogItemService.Item archive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->items.archive(a,tenantId,itemId,body.expectedVersion()));
    }

}

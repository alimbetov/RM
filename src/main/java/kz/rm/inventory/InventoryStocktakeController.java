package kz.rm.inventory;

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
import kz.rm.inventory.dto.InventoryStocktakeDto;
/** Qualification-only adapter; existing services enforce domain authorization. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-INV-002"},journeys={"INVENTORY_STOCKTAKE_REOPEN"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/inventory/stocktakes")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class InventoryStocktakeController {
    private final NativeSessionService sessions;
    private final AuthenticatedInventoryQueries queries;
    private final AuthenticatedInventoryCommands commands;
    public InventoryStocktakeController(NativeSessionService sessions,AuthenticatedInventoryQueries queries,AuthenticatedInventoryCommands commands) {
        this.sessions=sessions;
        this.queries=queries;
        this.commands=commands;
    }

    public record Start(@NotNull UUID locationId,@NotEmpty @Size(max=100) List<@NotNull UUID> itemIds,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Count(@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal counted,@NotNull @PositiveOrZero Long expectedLineVersion) {}
    public record RequestKey(@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping
    public InventoryStocktakeDto start(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Start body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.startStocktake(a,tenantId,body.locationId(),body.itemIds(),body.requestKey()));
    }

    @GetMapping
    public List<kz.rm.inventory.dto.InventoryStocktakeSummary> list(HttpServletRequest request,
            @PathVariable UUID tenantId,@RequestParam(required=false) UUID locationId,
            @RequestParam(required=false) kz.rm.inventory.dto.InventoryStocktakeSummary.Status status,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.stocktakes(a,tenantId,locationId,status,page,size));
    }

    @GetMapping("/{stocktakeId}")
    public InventoryStocktakeDto get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID stocktakeId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.stocktake(a,tenantId,stocktakeId));
    }

    @PutMapping("/{stocktakeId}/lines/{itemId}")
    public InventoryStocktakeDto count(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID stocktakeId,@PathVariable UUID itemId,@Valid @RequestBody Count body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.recordCount(a,tenantId,stocktakeId,itemId,body.counted(),body.expectedLineVersion()));
    }

    @PostMapping("/{stocktakeId}/post")
    public InventoryStocktakeDto post(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID stocktakeId,@Valid @RequestBody RequestKey body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.postStocktake(a,tenantId,stocktakeId,body.requestKey()));
    }

    @PostMapping("/{stocktakeId}/cancel")
    public InventoryStocktakeDto cancel(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID stocktakeId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.cancelStocktake(a,tenantId,stocktakeId));
    }

}

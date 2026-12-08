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
import kz.rm.inventory.dto.*;
/** Qualification-only adapter; existing services enforce domain authorization. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/inventory")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class InventoryStockController {
    private final NativeSessionService sessions;
    private final AuthenticatedInventoryQueries queries;
    private final AuthenticatedInventoryCommands commands;
    public InventoryStockController(NativeSessionService sessions,AuthenticatedInventoryQueries queries,AuthenticatedInventoryCommands commands) {
        this.sessions=sessions;
        this.queries=queries;
        this.commands=commands;
    }

    public record Movement(@NotNull UUID locationId,@NotNull UUID itemId,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal quantity,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Correction(@NotNull UUID locationId,@NotNull UUID itemId,@NotNull @Digits(integer=15,fraction=4) BigDecimal delta,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record WriteOff(@NotNull UUID locationId,@NotNull UUID itemId,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal quantity,@NotNull InventoryMovementService.WriteOffCause cause,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Transfer(@NotNull UUID sourceLocationId,@NotNull UUID targetLocationId,@NotNull UUID itemId,@NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal quantity,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping("/positions")
    public BusinessHttpPage<StockBalanceDto> search(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID locationId,@RequestParam(required=false) UUID itemId,@RequestParam(defaultValue="false") boolean availableOnly,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.search(a,tenantId,new StockSearch(locationId,itemId,availableOnly),page,size)));
    }

    @GetMapping("/positions/{locationId}/{itemId}")
    public StockBalanceDto position(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,@PathVariable UUID itemId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.getPosition(a,tenantId,locationId,itemId));
    }

    @GetMapping("/movements")
    public BusinessHttpPage<InventoryMovementDto> movements(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID locationId,@RequestParam(required=false) UUID itemId,@RequestParam(required=false) @Pattern(regexp="[A-Z_]{1,64}") String reasonCode,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant before,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.searchMovements(a,tenantId,new InventoryMovementSearch(locationId,itemId,reasonCode,from,before),page,size)));
    }

    @GetMapping("/reservations")
    public BusinessHttpPage<AuthenticatedInventoryQueries.ReservationView> reservations(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) UUID locationId,@RequestParam(required=false) UUID itemId,
            @RequestParam(required=false) UUID orderId,@RequestParam(required=false) InventoryReservationService.State state,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.reservations(a,tenantId,locationId,itemId,orderId,state,page,size)));
    }

    @GetMapping("/reservations/{reservationId}")
    public AuthenticatedInventoryQueries.ReservationView reservation(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID reservationId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.reservation(a,tenantId,reservationId));
    }

    @GetMapping("/reservations/{reservationId}/events")
    public BusinessHttpPage<InventoryReservationEventDto> reservationEvents(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID reservationId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.reservationHistory(a,tenantId,reservationId,page,size)));
    }

    @GetMapping("/receipts")
    public BusinessHttpPage<InventoryMovementDto> receipts(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) UUID locationId,@RequestParam(required=false) UUID itemId,
            @RequestParam(required=false) Instant from,@RequestParam(required=false) Instant before,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.receipts(a,tenantId,locationId,itemId,from,before,page,size)));
    }

    @GetMapping("/receipts/{receiptId}")
    public InventoryMovementDto receiptDetail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID receiptId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.receipt(a,tenantId,receiptId));
    }

    @GetMapping("/transfers")
    public BusinessHttpPage<StockTransferDto> transfers(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) UUID locationId,@RequestParam(required=false) UUID itemId,
            @RequestParam(required=false) Instant from,@RequestParam(required=false) Instant before,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.transfers(a,tenantId,locationId,itemId,from,before,page,size)));
    }

    @GetMapping("/transfers/{transferId}")
    public StockTransferDetailDto transferDetail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID transferId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.transfer(a,tenantId,transferId));
    }

    @PostMapping("/receipts")
    public InventoryMovementService.Movement receive(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Movement body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.receive(a,tenantId,body.locationId(),body.itemId(),body.requestKey(),body.quantity()));
    }

    @PostMapping("/corrections")
    public InventoryMovementService.Movement correct(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Correction body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.correct(a,tenantId,body.locationId(),body.itemId(),body.requestKey(),body.delta()));
    }

    @PostMapping("/write-offs")
    public InventoryMovementService.Movement writeOff(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody WriteOff body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.writeOff(a,tenantId,body.locationId(),body.itemId(),body.requestKey(),body.quantity(),body.cause()));
    }

    @PostMapping("/transfers")
    public StockTransferDto transfer(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Transfer body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.transfer(a,tenantId,body.sourceLocationId(),body.targetLocationId(),body.itemId(),body.quantity(),body.requestKey()));
    }

}

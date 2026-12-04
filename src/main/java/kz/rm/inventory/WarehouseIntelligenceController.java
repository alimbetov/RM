package kz.rm.inventory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import kz.rm.http.BusinessHttpPage;
import kz.rm.iam.*;
import kz.rm.inventory.dto.*;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.dto.LocationDto;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/intelligence/warehouses")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class WarehouseIntelligenceController {
    private final NativeSessionService sessions;
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    private final AuthenticatedInventoryQueries inventory;
    private final AuthenticatedOrganizationLocations locations;
    private final WarehouseReservationAnalytics analytics;
    private final WarehouseHistoricalAnalytics historical;
    public WarehouseIntelligenceController(NativeSessionService sessions,TenantAuthorization authorization,
            WarehouseStaffScopeService scopes,AuthenticatedInventoryQueries inventory,
            AuthenticatedOrganizationLocations locations,WarehouseReservationAnalytics analytics,WarehouseHistoricalAnalytics historical){
        this.sessions=sessions;this.authorization=authorization;this.scopes=scopes;
        this.inventory=inventory;this.locations=locations;this.analytics=analytics;this.historical=historical;
    }
    public record Overview(LocationDto warehouse,BusinessHttpPage<StockBalanceDto> positions) {}
    public record Position(StockBalanceDto balance,BusinessHttpPage<InventoryMovementDto> movements) {}
    private void admit(VerifiedActor actor,UUID tenant,UUID warehouse){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        // Location read permission must precede the warehouse scope lock.
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
    }
    @GetMapping("/{warehouseId}/overview")
    public Overview overview(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),actor->{
            admit(actor,tenantId,warehouseId);
            return new Overview(locations.get(actor,tenantId,warehouseId),BusinessHttpPage.from(
                inventory.search(actor,tenantId,new StockSearch(warehouseId,null,false),page,size)));
        });
    }
    @GetMapping("/{warehouseId}/items/{itemId}")
    public Position position(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,
            @PathVariable UUID itemId,
            @RequestParam(required=false) @Pattern(regexp="[A-Z_]{1,64}") String reasonCode,
            @RequestParam(required=false) Instant from,
            @RequestParam(required=false) Instant before,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),actor->{
            admit(actor,tenantId,warehouseId);
            return new Position(inventory.getPosition(actor,tenantId,warehouseId,itemId),
                BusinessHttpPage.from(inventory.searchMovements(actor,tenantId,
                    new InventoryMovementSearch(warehouseId,itemId,reasonCode,from,before),page,size)));
        });
    }
    @GetMapping("/{warehouseId}/items/{itemId}/reservation-summary")
    public WarehouseReservationAnalytics.Summary reservationSummary(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID warehouseId,@PathVariable UUID itemId){
        return sessions.withActor(NativeSessionCookie.require(request),actor->analytics.read(actor,tenantId,warehouseId,itemId));
    }
    @GetMapping("/{warehouseId}/items/{itemId}/movement-summary")
    public WarehouseReservationAnalytics.MovementSummary movementSummary(HttpServletRequest request,
            @PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID itemId,
            @RequestParam java.time.Instant from,@RequestParam java.time.Instant to){
        return sessions.withActor(NativeSessionCookie.require(request),
            actor->analytics.movements(actor,tenantId,warehouseId,itemId,from,to));
    }
    @GetMapping("/{warehouseId}/items/{itemId}/historical-summary")
    public WarehouseHistoricalAnalytics.Result historicalSummary(HttpServletRequest request,
            @PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID itemId,
            @RequestParam java.time.Instant from,@RequestParam java.time.Instant to){
        return sessions.withActor(NativeSessionCookie.require(request),
            actor->historical.read(actor,tenantId,warehouseId,itemId,from,to));
    }
}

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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class WarehouseReturnController {
    private final NativeSessionService sessions;
    private final SalesReturnPhysicalService physical;
    private final SalesReturnQuarantineResolutionService quarantine;
    private final SalesReturnQueryService queries;
    public WarehouseReturnController(NativeSessionService sessions,SalesReturnPhysicalService physical,SalesReturnQuarantineResolutionService quarantine,SalesReturnQueryService queries) {
        this.sessions=sessions;
        this.physical=physical;
        this.quarantine=quarantine;
        this.queries=queries;
    }
    public record Receive(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String rawProof,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,89}") String requestKey) {
        @Override public String toString(){return "Receive[rawProof=REDACTED]";}
    }
    public record Inspect(@NotNull @PositiveOrZero Long expectedVersion,@NotNull SalesReturnPhysicalService.Disposition disposition,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}") String evidence,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,89}") String requestKey) {}
    public record Post(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,89}") String requestKey) {}
    public record Resolve(@NotNull @PositiveOrZero Long expectedVersion,@NotNull SalesReturnQuarantineResolutionService.Action action,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}") String evidence,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}") String requestKey) {}

    @GetMapping
    public List<SalesReturnQueryService.Summary> list(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@RequestParam(required=false) SalesReturnState state,@RequestParam(required=false) UUID itemId,@RequestParam(required=false) UUID orderId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.warehouseList(a,tenantId,warehouseId,state,itemId,orderId,page,size));
    }

    @GetMapping("/{returnId}")
    public SalesReturnQueryService.Detail detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID returnId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.warehouseDetail(a,tenantId,warehouseId,returnId));
    }

    @PostMapping("/{returnId}/receive")
    public SalesReturnPhysicalService.Result receive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID returnId,@Valid @RequestBody Receive body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->physical.receive(a,tenantId,warehouseId,returnId,body.expectedVersion(),body.rawProof(),body.requestKey()));
    }

    @PostMapping("/{returnId}/inspect")
    public SalesReturnPhysicalService.Result inspect(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID returnId,@Valid @RequestBody Inspect body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->physical.inspect(a,tenantId,warehouseId,returnId,body.expectedVersion(),body.disposition(),body.evidence(),body.requestKey()));
    }

    @PostMapping("/{returnId}/post")
    public SalesReturnPhysicalService.Result post(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID returnId,@Valid @RequestBody Post body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->physical.post(a,tenantId,warehouseId,returnId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{returnId}/quarantine/resolve")
    public SalesReturnQuarantineResolutionService.Resolved resolve(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID returnId,@Valid @RequestBody Resolve body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->quarantine.resolve(a,tenantId,warehouseId,returnId,body.expectedVersion(),body.action(),body.evidence(),body.requestKey()));
    }

}

package kz.rm.sales;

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
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/packaging-catalog")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PackagingCatalogController {
    private final NativeSessionService sessions;
    private final PackagingServiceCatalogService catalog;
    public PackagingCatalogController(NativeSessionService sessions,PackagingServiceCatalogService catalog) {
        this.sessions=sessions;
        this.catalog=catalog;
    }

    public record Publish(@NotBlank @Size(max=160) String name,@NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal price,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer=1,fraction=4) BigDecimal tax,@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,40}") String policyVersion,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Deactivate(@NotNull @Positive Long expectedVersion,@NotNull @PositiveOrZero Long expectedRevision) {}

    @GetMapping
    public List<PackagingServiceCatalogService.Head> list(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) Boolean active,@RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->catalog.list(a,tenantId,active,page,size));
    }

    @GetMapping("/{code}")
    public PackagingServiceCatalogService.Head current(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable @Pattern(regexp="[A-Z][A-Z0-9_]{1,39}") String code) {
        return sessions.withActor(NativeSessionCookie.require(request),a->catalog.current(a,tenantId,code));
    }

    @PutMapping("/{code}")
    public PackagingServiceCatalogService.Head publish(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable @Pattern(regexp="[A-Z][A-Z0-9_]{1,39}") String code,@Valid @RequestBody Publish body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->catalog.publish(a,tenantId,code,body.name(),body.price(),body.currency(),body.tax(),body.policyVersion(),body.expectedVersion()));
    }

    @PostMapping("/{code}/deactivate")
    public PackagingServiceCatalogService.Head deactivate(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable @Pattern(regexp="[A-Z][A-Z0-9_]{1,39}") String code,@Valid @RequestBody Deactivate body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->catalog.deactivate(a,tenantId,code,body.expectedVersion(),body.expectedRevision()));
    }

}

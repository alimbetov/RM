package kz.rm.intelligence;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Qualification-only read operations. No projection mutation or decision execution. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/intelligence")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IntelligenceController {
    private final NativeSessionService sessions;
    private final AuthorizedAnalyticalReadService reader;
    private final BusinessConclusionService conclusions;
    private final AuthorizedAbcXyzService classification;

    public IntelligenceController(NativeSessionService sessions,AuthorizedAnalyticalReadService reader,
                                  BusinessConclusionService conclusions,AuthorizedAbcXyzService classification) {
        this.sessions=sessions;this.reader=reader;this.conclusions=conclusions;this.classification=classification;
    }

    public record MetricInput(@NotNull AuthorizedAnalyticalReadService.Metric metric,
        @NotNull @Positive Long calendarVersion,@NotNull PeriodResolver.Code period,
        @NotNull LocalDate anchor,@Pattern(regexp="[0-9]{9}") String region,UUID group,UUID sku,
        @NotNull @Size(max=100) List<@NotNull UUID> warehouses,
        @Pattern(regexp="[A-Z]{3}") String currency) {
        AuthorizedAnalyticalReadService.Query query(){
            return new AuthorizedAnalyticalReadService.Query(metric,calendarVersion,period,anchor,
                region,group,sku,warehouses,currency);
        }
    }

    public record WindowInput(@NotNull @Valid MetricInput scope,
        @NotNull @Size(min=1,max=12) List<@NotNull LocalDate> anchors) {}
    public record WindowPoint(LocalDate anchor,AuthorizedAnalyticalReadService.Result result) {}
    public record MetricWindow(List<WindowPoint> points) {
        public MetricWindow {points=List.copyOf(points);}
    }

    public record DashboardInput(@NotNull @Size(min=1,max=3) List<@NotNull @Valid MetricInput> scopes,
        @NotNull @Size(min=1,max=12) List<@NotNull LocalDate> anchors) {}
    public record DashboardSeries(AuthorizedAnalyticalReadService.Metric metric,MetricWindow window) {}
    public record Dashboard(List<DashboardSeries> series) {
        public Dashboard {series=List.copyOf(series);}
    }

    @PostMapping("/metrics/dashboard")
    public Dashboard dashboard(HttpServletRequest request,@PathVariable UUID tenantId,
            @Valid @RequestBody DashboardInput input){
        return sessions.withActorReadCommitted(NativeSessionCookie.require(request),actor->{
            var queries=input.scopes().stream().map(MetricInput::query).toList();
            var dates=List.copyOf(input.anchors());
            var windows=reader.readMetricWindows(actor,tenantId,queries,dates);
            if(windows.size()!=queries.size())throw new IllegalStateException("ANALYTICAL_WINDOW_INCOMPLETE");
            return new Dashboard(java.util.stream.IntStream.range(0,queries.size())
                .mapToObj(i->new DashboardSeries(queries.get(i).metric(),toWindow(dates,windows.get(i)))).toList());
        });
    }

    private static MetricWindow toWindow(List<LocalDate> dates,List<AuthorizedAnalyticalReadService.Result> results){
        if(results.size()!=dates.size())throw new IllegalStateException("ANALYTICAL_WINDOW_INCOMPLETE");
        if(results.stream().map(AuthorizedAnalyticalReadService.Result::period).distinct().count()!=results.size())
            throw new IllegalArgumentException("ANALYTICAL_DUPLICATE_PERIOD");
        return new MetricWindow(java.util.stream.IntStream.range(0,dates.size())
            .mapToObj(i->new WindowPoint(dates.get(i),results.get(i))).toList());
    }

    public record PatternInput(@NotNull @Valid MetricInput scope,
        @NotNull @Size(min=2,max=12) List<@NotNull LocalDate> anchors,
        @NotNull @Positive Integer policyVersion,
        @NotNull @PositiveOrZero @Digits(integer=18,fraction=8) BigDecimal absoluteThreshold,
        @NotNull @PositiveOrZero @Digits(integer=18,fraction=8) BigDecimal relativeThreshold,
        @NotNull @Positive Integer anomalyPolicyVersion,
        @NotNull @Positive @Digits(integer=8,fraction=8) BigDecimal sigmaMultiplier,
        @NotNull @PositiveOrZero @Digits(integer=8,fraction=8) BigDecimal maxBaselineCv) {}

    public record FactorInput(@NotNull @Valid MetricInput scope,@NotNull LocalDate prior,
        @NotNull @Positive Integer policyVersion,
        @NotNull @PositiveOrZero @Digits(integer=18,fraction=8) BigDecimal absoluteThreshold,
        @NotNull @PositiveOrZero @Digits(integer=18,fraction=8) BigDecimal relativeThreshold) {}

    @PostMapping("/metrics/query")
    public AuthorizedAnalyticalReadService.Result metric(HttpServletRequest request,
            @PathVariable UUID tenantId,@Valid @RequestBody MetricInput input){
        return sessions.withActorReadCommitted(NativeSessionCookie.require(request),
            actor->reader.read(actor,tenantId,input.query()));
    }

    @PostMapping("/metrics/window")
    public MetricWindow window(HttpServletRequest request,@PathVariable UUID tenantId,
            @Valid @RequestBody WindowInput input){
        return sessions.withActorReadCommitted(NativeSessionCookie.require(request),actor->{
            var dates=List.copyOf(input.anchors());
            if(dates.isEmpty()||dates.size()>12||new java.util.HashSet<>(dates).size()!=dates.size())
                throw new IllegalArgumentException("ANALYTICAL_WINDOW_SIZE");
            var results=reader.readWindow(actor,tenantId,input.scope().query(),dates);
            return toWindow(dates,results);
        });
    }

    @PostMapping("/conclusions/pattern")
    public BusinessConclusionService.Conclusion pattern(HttpServletRequest request,
            @PathVariable UUID tenantId,@Valid @RequestBody PatternInput input){
        return sessions.withActorReadCommitted(NativeSessionCookie.require(request),
            actor->conclusions.concludePattern(actor,tenantId,input.scope().query(),input.anchors(),
                input.policyVersion(),input.absoluteThreshold(),input.relativeThreshold(),
                input.anomalyPolicyVersion(),input.sigmaMultiplier(),input.maxBaselineCv()));
    }

    @PostMapping("/conclusions/factors")
    public BusinessConclusionService.Conclusion factors(HttpServletRequest request,
            @PathVariable UUID tenantId,@Valid @RequestBody FactorInput input){
        return sessions.withActorReadCommitted(NativeSessionCookie.require(request),
            actor->conclusions.concludeFactors(actor,tenantId,input.scope().query(),input.prior(),
                input.policyVersion(),input.absoluteThreshold(),input.relativeThreshold()));
    }
    @GetMapping("/warehouses/{warehouseId}/abc-xyz")
    public AuthorizedAbcXyzService.Result abcXyz(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID warehouseId,@RequestParam @Pattern(regexp="[A-Z]{3}") String currency,
            @RequestParam LocalDate endExclusive){
        return sessions.withActor(NativeSessionCookie.require(request),
            actor->classification.read(actor,tenantId,warehouseId,currency,endExclusive));
    }
}

package kz.rm.intelligence;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.url.ApiRoutes;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Staged owner request management; no scheduler or execution admission.
 * Existing published-report endpoints remain owned by NativeReportController. */
@RestController
@RequestMapping(ApiRoutes.TENANTS)
@ConditionalOnProperty(name={"rm.security.native.qualification-enabled","rm.reporting.management.qualification-enabled","rm.security.native.management-http-qualification-enabled"},havingValue="true")
public class NativeReportJobController {
    private final NativeSessionService sessions;
    private final NativeReportRequestService requests;
    NativeReportJobController(NativeSessionService sessions,NativeReportRequestService requests){
        this.sessions=sessions;this.requests=requests;
    }
    public record Request(@NotBlank @Pattern(regexp="RM-R02") String reportCode,
        @NotNull @Positive Long calendarVersion,@NotNull LocalDate lastClosedMonth,
        @NotBlank @Size(max=128) String requestKey){}

    @GetMapping(ApiRoutes.REPORT_TEMPLATES)
    public ResponseEntity<List<NativeReportRequestService.Template>> templates(HttpServletRequest request,@PathVariable UUID tenantId){
        return noStore(sessions.withActor(NativeSessionCookie.require(request),a->requests.templates(a,tenantId)));
    }
    @PostMapping(ApiRoutes.REPORT_JOBS)
    public ResponseEntity<NativeReportRequestService.RequestStatus> register(HttpServletRequest request,@PathVariable UUID tenantId,
        @Valid @RequestBody Request body){
        // Registration only; never claims that an execution worker accepted the job.
        return noStore(sessions.withActor(NativeSessionCookie.require(request),a->
            requests.register(a,tenantId,body.calendarVersion(),body.lastClosedMonth(),body.requestKey())));
    }
    @GetMapping(ApiRoutes.REPORT_JOBS)
    public ResponseEntity<NativeReportRequestService.JobPage> list(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(required=false) UUID afterInstanceId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit){
        return noStore(sessions.withActor(NativeSessionCookie.require(request),a->requests.list(a,tenantId,afterInstanceId,limit)));
    }
    @GetMapping(ApiRoutes.REPORT_JOB_DETAIL)
    public ResponseEntity<NativeReportRequestService.Job> detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID instanceId){
        return noStore(sessions.withActor(NativeSessionCookie.require(request),a->requests.detail(a,tenantId,instanceId)));
    }
    @PostMapping(ApiRoutes.REPORT_JOB_RETRY)
    public ResponseEntity<NativeReportRequestService.Job> retry(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID instanceId){
        return noStore(sessions.withActor(NativeSessionCookie.require(request),a->requests.retry(a,tenantId,instanceId)));
    }
    private static <T> ResponseEntity<T> noStore(T value){
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(value);
    }
}

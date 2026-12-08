package kz.rm.files;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.tasks.ReportReadySignalProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Qualification-only direct Reporting/Radar access, independent of EVT delivery.
 * No storage pointer, owner capability or raw checksum exposed as JSON. */
@RestController
@RequestMapping(ApiRoutes.TENANTS)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class NativeReportController {
    private final NativeSessionService sessions;
    private final PublishedReportAccess access;
    private final ReportReadySignalProvider radar;
    public NativeReportController(NativeSessionService sessions,PublishedReportAccess access){
        this.sessions=sessions;this.access=access;this.radar=new ReportReadySignalProvider(access);
    }
    public record Card(UUID instanceId,String reportCode,String format,OffsetDateTime publishedAt,long sizeBytes){}
    public record Catalog(List<Card> items,PublishedReportAccess.Cursor next){}
    private static Card card(PublishedReportAccess.Item item){
        return new Card(item.instanceId(),item.reportCode(),item.format(),item.publishedAt(),item.sizeBytes());
    }
    private static PublishedReportAccess.Cursor cursor(OffsetDateTime afterPublishedAt,UUID afterInstanceId){
        if((afterPublishedAt==null)!=(afterInstanceId==null))throw new IllegalArgumentException("REPORT_CURSOR_PAIR");
        return afterPublishedAt==null?null:new PublishedReportAccess.Cursor(afterPublishedAt,afterInstanceId);
    }
    @GetMapping("/reports")
    public Catalog reports(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(required=false) String reportCode,@RequestParam(required=false) OffsetDateTime afterPublishedAt,
        @RequestParam(required=false) UUID afterInstanceId,@RequestParam(defaultValue="50") @Min(1) @Max(100) int limit){
        var page=access.listNative(sessions,NativeSessionCookie.require(request),tenantId,reportCode,
            cursor(afterPublishedAt,afterInstanceId),limit);
        return new Catalog(page.items().stream().map(NativeReportController::card).toList(),page.next());
    }
    @GetMapping(ApiRoutes.REPORT_DETAIL)
    public Card report(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID instanceId){
        return access.detailNative(sessions,NativeSessionCookie.require(request),tenantId,instanceId)
            .map(NativeReportController::card).orElseThrow(()->new SecurityException("REPORT_ACCESS_UNAVAILABLE"));
    }
    @GetMapping(ApiRoutes.REPORT_CONTENT)
    public ResponseEntity<byte[]> content(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID instanceId)throws IOException{
        var file=access.downloadNative(sessions,NativeSessionCookie.require(request),tenantId,instanceId);
        byte[] bytes=file.bytes();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .contentLength(bytes.length).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"report.xlsx\"")
            .header(HttpHeaders.CACHE_CONTROL,"no-store").header("X-Content-Type-Options","nosniff").body(bytes);
    }
    @GetMapping(ApiRoutes.RADAR_REPORTS)
    public ReportReadySignalProvider.Page readyReports(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(required=false) String reportCode,@RequestParam(required=false) OffsetDateTime afterPublishedAt,
        @RequestParam(required=false) UUID afterInstanceId,@RequestParam(defaultValue="50") @Min(1) @Max(100) int limit){
        return radar.listNative(sessions,NativeSessionCookie.require(request),tenantId,reportCode,
            cursor(afterPublishedAt,afterInstanceId),limit);
    }
}

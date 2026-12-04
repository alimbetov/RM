package kz.rm.tasks;

import kz.rm.files.PublishedReportAccess;
import kz.rm.iam.NativeSessionService;
import kz.rm.iam.VerifiedActor;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Dormant report-ready Radar provider. No delivery dependency or alternate authorization.
 * Typed navigation target, not a storage URL or admitted HTTP route. */
public final class ReportReadySignalProvider {
    private final PublishedReportAccess access;
    public ReportReadySignalProvider(PublishedReportAccess access){this.access=Objects.requireNonNull(access);}
    public record Target(UUID tenantId,UUID instanceId){}
    public record Signal(String kind,String reportCode,String format,OffsetDateTime publishedAt,Target target){}
    public record Page(List<Signal> signals,PublishedReportAccess.Cursor next){
        public Page{signals=List.copyOf(signals);}
    }
    public Page list(VerifiedActor actor,UUID tenant,String code,PublishedReportAccess.Cursor after,int limit){
        return project(tenant,access.list(actor,tenant,code,after,limit));
    }
    public Page listNative(NativeSessionService sessions,String token,UUID tenant,String code,PublishedReportAccess.Cursor after,int limit){
        return project(tenant,access.listNative(sessions,token,tenant,code,after,limit));
    }
    private Page project(UUID tenant,PublishedReportAccess.Page page){
        return new Page(page.items().stream().map(i->new Signal("REPORT_READY",i.reportCode(),i.format(),
            i.publishedAt(),new Target(tenant,i.instanceId()))).toList(),page.next());
    }
}

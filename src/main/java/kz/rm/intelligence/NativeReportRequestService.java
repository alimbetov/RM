package kz.rm.intelligence;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/** Native admission and exact-request recovery only. No execution identity,
 * scheduler activation, HTTP route or claim is granted by this receipt. */
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class NativeReportRequestService {
    private final JdbcTemplate jdbc;
    private final AuthorizedAnalyticalReadService reader;
    private final TenantAuthorization authorization;
    NativeReportRequestService(JdbcTemplate jdbc,AuthorizedAnalyticalReadService reader,TenantAuthorization authorization){
        this.jdbc=jdbc;this.reader=reader;this.authorization=authorization;
    }
    public enum Stage {
        REGISTERED, DATASET_BUILDING, DATASET_RECOVERY_REQUIRED, DATASET_SEALED,
        FILE_STAGED, FILE_AVAILABLE, FILE_REJECTED, PUBLICATION_RECORDED
    }
    public record RequestStatus(UUID instanceId,OffsetDateTime createdAt,Stage stage){}
    private record Binding(String scope,String request){}
    public RequestStatus register(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        var binding=admit(actor,tenant,calendar,month,key);
        UUID instance=Objects.requireNonNull(jdbc.queryForObject(
            "SELECT reporting.int_report_register_request(?,?,?,?,?,?,?)",UUID.class,
            tenant,UUID.randomUUID(),key,binding.request(),binding.scope(),"RM-R02","1"));
        var status=find(tenant,key,binding);
        if(!instance.equals(status.instanceId()))throw new IllegalStateException("REPORT_REQUEST_BINDING");
        return status;
    }
    /** Read-only in business terms; does not allocate, select or retry work. */
    public RequestStatus status(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        return find(tenant,key,admit(actor,tenant,calendar,month,key));
    }
    private Binding admit(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        if(actor==null||!actor.isNativeSession())throw new SecurityException("REPORT_NATIVE_SESSION_REQUIRED");
        if(tenant==null||calendar<1||month==null||month.getDayOfMonth()!=1||key==null||key.isBlank()||key.length()>128)
            throw new IllegalArgumentException("R02_REQUEST");
        // Reuse the same owner permissions, immutable request digest and scope
        // as materialization. Native session retains its account fence.
        for(var permission:java.util.List.of(DomainPermission.REPORT_GENERATE,DomainPermission.FILES_UPLOAD,
                DomainPermission.FILES_READ,DomainPermission.FILES_ATTACH))
            authorization.requireForCommand(actor.userId(),tenant,permission);
        var policy=reader.admitAccountingPolicy(actor,tenant);
        var queries=SalesReportMaterializer.requestQueries(calendar,month,policy);
        reader.admitReportRecovery(actor,tenant,queries);
        var zone=jdbc.query("SELECT zone_id FROM crm.int_calendar_policy WHERE tenant_id=? AND version=? AND effective_from<=clock_timestamp()",
            rs->rs.next()?rs.getString(1):null,tenant,calendar);
        if(zone==null)throw new IllegalArgumentException("REPORT_CALENDAR_NOT_AVAILABLE");
        var end=PeriodResolver.resolve(PeriodResolver.Code.M,month,new PeriodResolver.Policy(ZoneId.of(zone),calendar)).endExclusive();
        var now=Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class)).toInstant();
        if(end.isAfter(now))throw new IllegalArgumentException("REPORT_MONTH_NOT_CLOSED");
        String scope=ReportSourceManifest.scopeDigest(tenant,queries);
        return new Binding(scope,SalesReportMaterializer.requestDigest(actor.userId(),scope,policy));
    }
    private RequestStatus find(UUID tenant,String key,Binding binding){
        var result=jdbc.query("""
            SELECT i.instance_id,i.created_at,
              CASE
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_publication p
                  WHERE p.tenant_id=i.tenant_id AND p.instance_id=i.instance_id AND p.format_code='XLSX')
                THEN 'PUBLICATION_RECORDED'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_file_intent f JOIN crm.file_object o
                  ON o.tenant_id=f.tenant_id AND o.id=f.file_id
                  WHERE f.tenant_id=i.tenant_id AND f.instance_id=i.instance_id AND f.format_code='XLSX'
                    AND o.state='REJECTED') THEN 'FILE_REJECTED'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_file_intent f JOIN crm.file_object o
                  ON o.tenant_id=f.tenant_id AND o.id=f.file_id
                  WHERE f.tenant_id=i.tenant_id AND f.instance_id=i.instance_id AND f.format_code='XLSX'
                    AND o.state='AVAILABLE' AND o.scan_status='CLEAN') THEN 'FILE_AVAILABLE'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_file_intent f JOIN crm.file_object o
                  ON o.tenant_id=f.tenant_id AND o.id=f.file_id
                  WHERE f.tenant_id=i.tenant_id AND f.instance_id=i.instance_id AND f.format_code='XLSX'
                    AND o.state='STAGED') THEN 'FILE_STAGED'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_request_attempt l JOIN reporting.int_report_dataset_attempt a
                  USING(tenant_id,dataset_id,staging_date) WHERE l.tenant_id=i.tenant_id AND l.instance_id=i.instance_id
                  AND l.abandoned_at IS NULL AND a.build_state='READY') THEN 'DATASET_SEALED'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_request_attempt l JOIN reporting.int_report_dataset_attempt a
                  USING(tenant_id,dataset_id,staging_date) WHERE l.tenant_id=i.tenant_id AND l.instance_id=i.instance_id
                  AND l.abandoned_at IS NULL AND a.build_until>clock_timestamp()) THEN 'DATASET_BUILDING'
              WHEN EXISTS(SELECT 1 FROM reporting.int_report_request_attempt l
                  WHERE l.tenant_id=i.tenant_id AND l.instance_id=i.instance_id) THEN 'DATASET_RECOVERY_REQUIRED'
              ELSE 'REGISTERED' END AS stage
            FROM reporting.int_report_instance i
            WHERE i.tenant_id=? AND i.idempotency_key=? AND i.scope_digest=? AND i.request_digest=?
              AND i.report_code='RM-R02' AND i.template_version='1'
            """,rs->rs.next()?new RequestStatus(rs.getObject(1,UUID.class),rs.getObject(2,OffsetDateTime.class),
                Stage.valueOf(rs.getString(3))):null,tenant,key,binding.scope(),binding.request());
        if(result==null)throw new SecurityException("REPORT_REQUEST_UNAVAILABLE");
        return result;
    }
}

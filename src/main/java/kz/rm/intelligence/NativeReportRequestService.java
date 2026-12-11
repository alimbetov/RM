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
import java.util.List;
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
    public enum ExecutionState { NOT_CLAIMED, RUNNING, RECOVERY_REQUIRED, RETRY_PENDING, FAILED, EXHAUSTED, COMPLETED }
    public record Job(UUID instanceId,OffsetDateTime createdAt,Stage stage,long calendarVersion,LocalDate lastClosedMonth,
                      ExecutionState executionState,long attempt){}
    public record JobPage(List<Job> items,UUID nextAfterInstanceId){}
    public record Template(String reportCode,String templateVersion,String format,int months){}
    public List<Template> templates(VerifiedActor actor,UUID tenant){
        admitDiscovery(actor,tenant);
        // Candidate templates only; does not assert data coverage or execution readiness.
        return List.of(new Template("RM-R02","1","XLSX",24));
    }
    private record Binding(String scope,String request){}
    private record Provenance(UUID requester,long calendar,LocalDate month){}
    public RequestStatus register(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        var binding=admit(actor,tenant,calendar,month,key);
        UUID instance=Objects.requireNonNull(jdbc.queryForObject(
            "SELECT reporting.int_report_register_request(?,?,?,?,?,?,?)",UUID.class,
            tenant,UUID.randomUUID(),key,binding.request(),binding.scope(),"RM-R02","1"));
        jdbc.update("""
            INSERT INTO reporting.int_report_request_provenance(tenant_id,instance_id,requester_id,calendar_version,last_closed_month)
            VALUES(?,?,?,?,?) ON CONFLICT(tenant_id,instance_id) DO NOTHING
            """,tenant,instance,actor.userId(),calendar,month);
        var owner=provenance(tenant,instance);
        if(!new Provenance(actor.userId(),calendar,month).equals(owner))
            throw new SecurityException("REPORT_REQUEST_UNAVAILABLE");
        var status=find(tenant,key,binding);
        if(!instance.equals(status.instanceId()))throw new IllegalStateException("REPORT_REQUEST_BINDING");
        return status;
    }
    /** Read-only in business terms; does not allocate, select or retry work. */
    public RequestStatus status(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        return find(tenant,key,admit(actor,tenant,calendar,month,key));
    }
    public Job detail(VerifiedActor actor,UUID tenant,UUID instance){
        admitDiscovery(actor,tenant);
        if(instance==null)throw new IllegalArgumentException("REPORT_REQUEST_INSTANCE");
        var rows=jobs(actor,tenant,instance,null,1);
        if(rows.isEmpty())throw new SecurityException("REPORT_REQUEST_UNAVAILABLE");
        return rows.getFirst();
    }
    public JobPage list(VerifiedActor actor,UUID tenant,UUID afterInstanceId,int limit){
        admitDiscovery(actor,tenant);
        if(limit<1||limit>100)throw new IllegalArgumentException("REPORT_REQUEST_PAGE_LIMIT");
        var rows=jobs(actor,tenant,null,afterInstanceId,limit+1);
        var items=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        return new JobPage(items,rows.size()>limit?items.getLast().instanceId():null);
    }
    /** Owner retry is a durable state transition, not a fabricated publication. */
    public Job retry(VerifiedActor actor,UUID tenant,UUID instance){
        var before=detail(actor,tenant,instance);
        if(before.stage()==Stage.PUBLICATION_RECORDED||before.stage()==Stage.FILE_REJECTED)
            throw new ReportJobConflict(ReportJobConflict.Code.REPORT_RETRY_NOT_ALLOWED);
        if(before.executionState()==ExecutionState.RETRY_PENDING)return before;
        if(before.executionState()!=ExecutionState.FAILED&&before.executionState()!=ExecutionState.RECOVERY_REQUIRED)
            throw new ReportJobConflict(ReportJobConflict.Code.REPORT_RETRY_NOT_ALLOWED);
        int changed=jdbc.update("""
            UPDATE reporting.int_report_execution e SET state='PENDING',lease_until=NULL
            WHERE e.tenant_id=? AND e.instance_id=? AND e.token=? AND e.token<5
              AND (e.state='FAILED' OR (e.state='RUNNING' AND e.lease_until<=clock_timestamp()))
              AND NOT EXISTS(SELECT 1 FROM reporting.int_report_publication p
                    WHERE p.tenant_id=e.tenant_id AND p.instance_id=e.instance_id)
            """,tenant,instance,before.attempt());
        var after=detail(actor,tenant,instance);
        if(changed!=1&&after.executionState()!=ExecutionState.RETRY_PENDING)
            throw new ReportJobConflict(ReportJobConflict.Code.REPORT_RETRY_NOT_ALLOWED);
        return after;
    }
    private void admitDiscovery(VerifiedActor actor,UUID tenant){
        if(actor==null||!actor.isNativeSession())throw new SecurityException("REPORT_NATIVE_SESSION_REQUIRED");
        if(tenant==null)throw new IllegalArgumentException("REPORT_REQUEST_TENANT");
        requireGrants(actor,tenant);
    }
    private void requireGrants(VerifiedActor actor,UUID tenant){
        for(var permission:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.SALES_ORDER_READ,
                DomainPermission.FILES_UPLOAD,DomainPermission.FILES_READ,DomainPermission.FILES_ATTACH))
            authorization.requireForCommand(actor.userId(),tenant,permission);
    }
    private Provenance provenance(UUID tenant,UUID instance){
        return jdbc.query("""
            SELECT requester_id,calendar_version,last_closed_month
            FROM reporting.int_report_request_provenance WHERE tenant_id=? AND instance_id=?
            """,rs->rs.next()?new Provenance(rs.getObject(1,UUID.class),rs.getLong(2),rs.getObject(3,LocalDate.class)):null,
            tenant,instance);
    }
    private List<Job> jobs(VerifiedActor actor,UUID tenant,UUID instance,UUID after,int limit){
        // Single bounded SQL statement; no N+1, no request key or digest in DTO.
        String sql="SELECT i.instance_id,i.created_at,"+STAGE_SQL+
            ", b.calendar_version,b.last_closed_month,"+EXECUTION_SQL+
            ",coalesce(e.token,0) FROM reporting.int_report_instance i "+
            "JOIN reporting.int_report_request_provenance b USING(tenant_id,instance_id) "+
            "LEFT JOIN reporting.int_report_execution e USING(tenant_id,instance_id) "+
            "WHERE i.tenant_id=? AND b.requester_id=? AND i.report_code='RM-R02' AND i.template_version='1' "+
            "AND (CAST(? AS uuid) IS NULL OR i.instance_id=?) "+
            "AND (CAST(? AS uuid) IS NULL OR i.instance_id>?) ORDER BY i.instance_id LIMIT ?";
        return jdbc.query(sql,(rs,n)->new Job(rs.getObject(1,UUID.class),rs.getObject(2,OffsetDateTime.class),
            Stage.valueOf(rs.getString(3)),rs.getLong(4),rs.getObject(5,LocalDate.class),
            ExecutionState.valueOf(rs.getString(6)),rs.getLong(7)),
            tenant,actor.userId(),instance,instance,after,after,limit);
    }
    private Binding admit(VerifiedActor actor,UUID tenant,long calendar,LocalDate month,String key){
        if(actor==null||!actor.isNativeSession())throw new SecurityException("REPORT_NATIVE_SESSION_REQUIRED");
        if(tenant==null||calendar<1||month==null||month.getDayOfMonth()!=1||key==null||key.isBlank()||key.length()>128)
            throw new IllegalArgumentException("R02_REQUEST");
        // Reuse the same owner permissions, immutable request digest and scope
        // as materialization. Native session retains its account fence.
        requireGrants(actor,tenant);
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
    private static final String EXECUTION_SQL="""
        CASE WHEN EXISTS(SELECT 1 FROM reporting.int_report_publication p
            WHERE p.tenant_id=i.tenant_id AND p.instance_id=i.instance_id) THEN 'COMPLETED'
          WHEN e.token IS NULL THEN 'NOT_CLAIMED'
          WHEN e.state='RUNNING' AND e.lease_until>clock_timestamp() THEN 'RUNNING'
          WHEN e.token>=5 THEN 'EXHAUSTED'
          WHEN e.state='RUNNING' THEN 'RECOVERY_REQUIRED'
          WHEN e.state='PENDING' THEN 'RETRY_PENDING'
          ELSE 'FAILED' END AS execution_state
        """;
    private static final String STAGE_SQL="""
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
            """;
    private RequestStatus find(UUID tenant,String key,Binding binding){
        var result=jdbc.query("SELECT i.instance_id,i.created_at,"+STAGE_SQL+"""
            FROM reporting.int_report_instance i
            WHERE i.tenant_id=? AND i.idempotency_key=? AND i.scope_digest=? AND i.request_digest=?
              AND i.report_code='RM-R02' AND i.template_version='1'
            """,rs->rs.next()?new RequestStatus(rs.getObject(1,UUID.class),rs.getObject(2,OffsetDateTime.class),
                Stage.valueOf(rs.getString(3))):null,tenant,key,binding.scope(),binding.request());
        if(result==null)throw new SecurityException("REPORT_REQUEST_UNAVAILABLE");
        return result;
    }
}

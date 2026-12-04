package kz.rm.files;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Tenant-owned R02 catalog and binary admission service.
 * No cross-tenant audience, storage URL or generation permission.
 * Native reads use separate existing session admission callbacks. */
@org.springframework.stereotype.Service
public final class PublishedReportAccess {
    private static final String MIME="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final PlainReportStorage storage;
    private final TransactionTemplate tx;

    PublishedReportAccess(JdbcTemplate jdbc,TenantAuthorization authorization,
                          PlainReportStorage storage,PlatformTransactionManager manager){
        this.jdbc=Objects.requireNonNull(jdbc);
        this.authorization=Objects.requireNonNull(authorization);
        this.storage=Objects.requireNonNull(storage);
        tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(20);
    }
    public record Cursor(OffsetDateTime publishedAt,UUID instanceId){
        public Cursor{Objects.requireNonNull(publishedAt);Objects.requireNonNull(instanceId);}
    }
    public record Item(UUID instanceId,String reportCode,String format,
                       OffsetDateTime publishedAt,long sizeBytes,String sha256){}
    public record Page(List<Item> items,Cursor next){
        public Page{items=List.copyOf(items);}
    }
    /** Safe metadata + bounded verified bytes, not a reusable authorization permit. */
    public record Download(Item item,byte[] bytes){
        public Download{Objects.requireNonNull(item);bytes=bytes.clone();}
        @Override public byte[] bytes(){return bytes.clone();}
    }
    private record Pointer(Item item,UUID file,UUID attachment,String key,String provider,long version){}
    private static final String FROM="""
        FROM reporting.int_report_publication p
        JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
        JOIN reporting.int_report_file_intent fi USING(tenant_id,instance_id,format_code)
        JOIN reporting.int_report_consumer c ON c.tenant_id=p.tenant_id
            AND c.instance_id=p.instance_id AND c.consumer_id=p.consumer_id AND c.dataset_id=fi.dataset_id
        JOIN crm.file_attachment a ON a.tenant_id=p.tenant_id AND a.id=p.attachment_id
        JOIN crm.file_object f ON f.tenant_id=p.tenant_id AND f.id=p.file_id
        JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
        WHERE p.tenant_id=?
          AND i.report_code='RM-R02' AND i.template_version='1' AND p.format_code='XLSX'
          AND p.event_type='REPORT_PUBLISHED' AND fi.file_id=p.file_id
          AND fi.content_digest=p.content_digest AND fi.size_bytes=f.size_bytes
          AND c.state IN ('PUBLISHED_PENDING_ACK','PUBLISHED_ACK')
          AND c.token=p.consumer_token AND c.publication_digest=p.content_digest
          AND c.published_at=p.published_at
          AND a.file_id=p.file_id AND a.owner_type='REPORT_INSTANCE'
          AND a.owner_id=p.instance_id AND a.purpose='REPORT_XLSX'
          AND a.created_by=fi.requester_id AND a.detached_at IS NULL
          AND f.uploaded_by=fi.requester_id AND f.sha256=p.content_digest
          AND f.mime_type='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
          AND f.state='AVAILABLE' AND f.scan_status='CLEAN' AND f.content_class='CONFIDENTIAL'
          AND f.processing_token IS NULL AND f.processing_started_at IS NULL
          AND f.completed_at IS NOT NULL AND f.size_bytes BETWEEN 1 AND 2097152
          AND s.state='ACTIVE' AND s.encrypted_format_version=0
          AND s.provider IN ('LOCAL','RUSTFS')
        """;
    private static final String SELECT="""
        SELECT p.instance_id,i.report_code,p.format_code,p.published_at,f.size_bytes,p.content_digest
        """;
    private void ownTransaction(){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_ACCESS_OWN_TRANSACTION");
    }
    private void admit(VerifiedActor actor,UUID tenant){
        Objects.requireNonNull(actor);Objects.requireNonNull(tenant);
        jdbc.execute("SET LOCAL lock_timeout='2s'");
        jdbc.execute("SET LOCAL statement_timeout='20s'");
        UUID user=actor.userId();
        // Current R02 source scope is tenant-wide BOOKED metrics, no warehouse filter or PII.
        // Requester provenance is not an audience restriction for tenant-wide R02.
        // Other templates require independent source-scope admission.
        authorization.requireForCommand(user,tenant,DomainPermission.REPORT_READ);
        authorization.requireForCommand(user,tenant,DomainPermission.FILES_READ);
        authorization.requireForCommand(user,tenant,DomainPermission.SALES_ORDER_READ);
        actor.userId();
    }
    private static Item item(java.sql.ResultSet rs)throws java.sql.SQLException{
        return new Item(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),
            rs.getObject(4,OffsetDateTime.class),rs.getLong(5),rs.getString(6));
    }
    public Page list(VerifiedActor actor,UUID tenant,String reportCode,Cursor after,int limit){
        ownTransaction();
        return Objects.requireNonNull(tx.execute(status->listAdmitted(actor,tenant,reportCode,after,limit)));
    }
    public Page listNative(kz.rm.iam.NativeSessionService sessions,String token,UUID tenant,String reportCode,Cursor after,int limit){
        ownTransaction();
        return sessions.withActorReadCommitted(token,actor->listAdmitted(actor,tenant,reportCode,after,limit));
    }
    private Page listAdmitted(VerifiedActor actor,UUID tenant,String reportCode,Cursor after,int limit){
        if(limit<1||limit>100)throw new IllegalArgumentException("REPORT_PAGE_LIMIT");
        if(reportCode!=null&&!"RM-R02".equals(reportCode))throw new IllegalArgumentException("REPORT_CODE_NOT_ADMITTED");
        admit(actor,tenant);
        var args=new java.util.ArrayList<Object>(List.of(tenant));
        String where="";
        if(after!=null){
            where=" AND (p.published_at,p.instance_id)<(?,?) ";
            args.add(after.publishedAt());args.add(after.instanceId());
        }
        args.add(limit+1);
        var rows=jdbc.query(SELECT+FROM+where+" ORDER BY p.published_at DESC,p.instance_id DESC LIMIT ?",
            (rs,n)->item(rs),args.toArray());
        boolean more=rows.size()>limit;
        var page=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        var last=more?page.getLast():null;
        actor.userId();
        return new Page(page,last==null?null:new Cursor(last.publishedAt(),last.instanceId()));
    }
    public Optional<Item> detail(VerifiedActor actor,UUID tenant,UUID instance){
        ownTransaction();
        return Objects.requireNonNull(tx.execute(status->detailAdmitted(actor,tenant,instance)));
    }
    public Optional<Item> detailNative(kz.rm.iam.NativeSessionService sessions,String token,UUID tenant,UUID instance){
        ownTransaction();
        return sessions.withActorReadCommitted(token,actor->detailAdmitted(actor,tenant,instance));
    }
    private Optional<Item> detailAdmitted(VerifiedActor actor,UUID tenant,UUID instance){
        Objects.requireNonNull(instance);
        admit(actor,tenant);
        var rows=jdbc.query(SELECT+FROM+" AND p.instance_id=?",(rs,n)->item(rs),tenant,instance);
        if(rows.size()>1)throw new SecurityException("REPORT_ACCESS_AMBIGUOUS");
        actor.userId();
        return rows.stream().findFirst();
    }

    /** Typed event view uses exactly the catalog predicate, never the generator capability. */
    public record ReadyEvent(UUID eventId,Item report){}
    public Optional<ReadyEvent> event(VerifiedActor actor,UUID tenant,UUID event){
        ownTransaction();Objects.requireNonNull(event);
        return Objects.requireNonNull(tx.execute(status->eventAdmitted(actor,tenant,event)));
    }
    public Optional<ReadyEvent> eventNative(kz.rm.iam.NativeSessionService sessions,String token,UUID tenant,UUID event){
        ownTransaction();Objects.requireNonNull(event);
        return sessions.withActorReadCommitted(token,actor->eventAdmitted(actor,tenant,event));
    }
    private Optional<ReadyEvent> eventAdmitted(VerifiedActor actor,UUID tenant,UUID event){
        admit(actor,tenant);
        var rows=jdbc.query(SELECT+",p.event_id "+FROM+" AND p.event_id=?",
            (rs,n)->new ReadyEvent(rs.getObject(7,UUID.class),item(rs)),tenant,event);
        if(rows.size()>1)throw new SecurityException("REPORT_ACCESS_AMBIGUOUS");
        actor.userId();
        return rows.stream().findFirst();
    }
    /** Internal qualification seam: no new actor, no transaction escape.
     * Caller must hold a session/actor admission in the same transaction. */
    public Optional<ReadyEvent> eventInCurrentTransaction(VerifiedActor actor,UUID tenant,UUID event){
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new SecurityException("REPORT_EVENT_TRANSACTION_REQUIRED");
        Objects.requireNonNull(event);
        return eventAdmitted(actor,tenant,event);
    }
    private Pointer pointer(VerifiedActor actor,UUID tenant,UUID instance){
        admit(actor,tenant);
        var rows=jdbc.query(SELECT+",p.file_id,p.attachment_id,s.storage_key,s.provider,f.row_version "+FROM+
            " AND p.instance_id=? FOR SHARE OF f,s,a,c",
            (rs,n)->new Pointer(item(rs),rs.getObject(7,UUID.class),rs.getObject(8,UUID.class),
                rs.getString(9),rs.getString(10),rs.getLong(11)),tenant,instance);
        if(rows.size()!=1)throw new SecurityException("REPORT_ACCESS_UNAVAILABLE");
        actor.userId();
        return rows.getFirst();
    }
    /** Re-admit the same opaque session independently after storage I/O.
     * No native VerifiedActor or transaction marker escapes either callback. */
    public Download downloadNative(kz.rm.iam.NativeSessionService sessions,String token,UUID tenant,UUID instance)throws IOException{
        ownTransaction();Objects.requireNonNull(instance);
        Pointer before=sessions.withActorReadCommitted(token,actor->pointer(actor,tenant,instance));
        byte[] bytes=readVerified(tenant,before);
        try{
            return sessions.withActorReadCommitted(token,actor->finish(actor,tenant,instance,before,bytes));
        }finally{Arrays.fill(bytes,(byte)0);}
    }
    private byte[] readVerified(UUID tenant,Pointer before)throws IOException{
        var ref=PlainReportStorage.persisted(tenant,before.file(),before.key(),MIME,
            before.item().sizeBytes(),before.item().sha256());
        ref.requireKey(before.key(),"RUSTFS".equals(before.provider()),false);
        return storage.read(ref,before.key(),false,InputStream::readAllBytes);
    }
    private Download finish(VerifiedActor actor,UUID tenant,UUID instance,Pointer before,byte[] bytes){
        Pointer current=pointer(actor,tenant,instance);
        if(!before.equals(current))throw new SecurityException("REPORT_ACCESS_CHANGED");
        actor.userId();
        return new Download(current.item(),bytes);
    }
    public Download download(VerifiedActor actor,UUID tenant,UUID instance)throws IOException{
        ownTransaction();Objects.requireNonNull(instance);
        Pointer before=Objects.requireNonNull(tx.execute(status->pointer(actor,tenant,instance)));
        var ref=PlainReportStorage.persisted(tenant,before.file(),before.key(),MIME,
            before.item().sizeBytes(),before.item().sha256());
        ref.requireKey(before.key(),"RUSTFS".equals(before.provider()),false);
        // No remote I/O while database admission locks are held.
        byte[] bytes=storage.read(ref,before.key(),false,InputStream::readAllBytes);
        try{
            ref.verify(bytes);
            return Objects.requireNonNull(tx.execute(status->{
                Pointer current=pointer(actor,tenant,instance);
                if(!before.equals(current))throw new SecurityException("REPORT_ACCESS_CHANGED");
                actor.userId();
                // Admission linearizes here, under fresh IAM and pointer fences.
                return new Download(current.item(),bytes);
            }));
        }finally{Arrays.fill(bytes,(byte)0);}
    }
}

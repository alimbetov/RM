package kz.rm.files;

import kz.rm.http.BusinessHttpPage;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;

/** Explicit catalog media pool; private documents are not a tenant-wide library. */
@Service
public class EnterpriseMediaLibrary {
    public enum Scope { OWN_UPLOADS, CATALOG_MEDIA }
    public record Entry(UUID fileId,String mimeType,long sizeBytes,String state,String scanStatus,
                        Instant createdAt,long rowVersion,boolean downloadable){}
    private static final String PRIVATE_SCOPE="""
        f.content_class='INTERNAL' AND f.uploaded_by=?
        AND (f.request_key IS NULL OR substring(f.request_key,1,6)<>'QRIMG_')
        AND NOT EXISTS (SELECT 1 FROM crm.file_attachment a
            WHERE a.tenant_id=f.tenant_id AND a.file_id=f.id)
        AND NOT EXISTS (SELECT 1 FROM crm.file_catalog_public_variant v
            WHERE v.tenant_id=f.tenant_id AND (v.original_file_id=f.id OR v.derivative_file_id=f.id))
        """;
    private static final String MEDIA_SCOPE="""
        f.content_class='BUSINESS_PUBLIC_CANDIDATE' AND f.mime_type IN ('image/png','image/jpeg')
        AND ((f.state='AVAILABLE' AND f.scan_status='CLEAN') OR f.uploaded_by=?)
        AND NOT EXISTS (SELECT 1 FROM crm.file_attachment a
            WHERE a.tenant_id=f.tenant_id AND a.file_id=f.id)
        AND NOT EXISTS (SELECT 1 FROM crm.file_catalog_public_variant v
            WHERE v.tenant_id=f.tenant_id AND v.derivative_file_id=f.id)
        """;
    private static final String CLEAN="""
        f.state='AVAILABLE' AND f.scan_status='CLEAN' AND f.sha256 IS NOT NULL
        AND f.size_bytes BETWEEN 1 AND 26214400
        """;
    private static final String STORAGE="""
        EXISTS (SELECT 1 FROM crm.file_storage s WHERE s.tenant_id=f.tenant_id
          AND s.file_id=f.id AND s.state='ACTIVE' AND s.encrypted_format_version=0)
        """;
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final FileMetadataService metadata;
    EnterpriseMediaLibrary(JdbcTemplate jdbc,TenantAuthorization authorization,FileMetadataService metadata){
        this.jdbc=jdbc;this.authorization=authorization;this.metadata=metadata;
    }
    public FileUploadIntent begin(VerifiedActor actor,UUID tenant,String mime,long size,String key){
        return metadata.beginMedia(actor.userId(),tenant,mime,size,key);
    }
    private UUID admit(VerifiedActor actor,UUID tenant,Scope scope){
        if(actor==null||scope==null)throw new SecurityException("Media scope required");
        UUID user=actor.userId();
        authorization.requireForCommand(user,tenant,DomainPermission.FILES_READ);
        if(scope==Scope.CATALOG_MEDIA)authorization.requireForCommand(user,tenant,DomainPermission.CATALOG_READ);
        return user;
    }
    private static String scopeSql(Scope scope){return scope==Scope.CATALOG_MEDIA?MEDIA_SCOPE:PRIVATE_SCOPE;}

    public BusinessHttpPage<Entry> search(VerifiedActor actor,UUID tenant,Scope scope,UUID fileId,
                                          String mime,FileObject.State state,int page,int size){
        UUID user=admit(actor,tenant,scope);
        if(page<0||page>10000||size<1||size>100)throw new IllegalArgumentException("Invalid media page");
        if(mime!=null&&!Set.of("image/png","image/jpeg","image/webp","application/pdf").contains(mime))
            throw new IllegalArgumentException("Invalid media MIME");
        StringBuilder where=new StringBuilder(" WHERE f.tenant_id=? AND (").append(scopeSql(scope)).append(")");
        List<Object> args=new ArrayList<>(List.of(tenant,user));
        if(fileId!=null){where.append(" AND f.id=?");args.add(fileId);}
        if(mime!=null){where.append(" AND f.mime_type=?");args.add(mime);}
        if(state!=null){where.append(" AND f.state=?");args.add(state.name());}
        long total=jdbc.queryForObject("SELECT count(*) FROM crm.file_object f"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var rows=jdbc.query("SELECT f.id,f.mime_type,f.size_bytes,f.state,f.scan_status,f.created_at,f.row_version,("+CLEAN+" AND "+STORAGE+") AS downloadable FROM crm.file_object f"+
            where+" ORDER BY f.created_at DESC,f.id DESC LIMIT ? OFFSET ?",
            (rs,n)->new Entry(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getString(4),
                rs.getString(5),rs.getTimestamp(6).toInstant(),rs.getLong(7),rs.getBoolean(8)),args.toArray());
        return new BusinessHttpPage<>(rows,page,size,total,(int)Math.min(Integer.MAX_VALUE,(total+size-1)/size));
    }

    FileAttachmentService.VerifiedRead authorizeRead(VerifiedActor actor,UUID tenant,Scope scope,UUID fileId){
        UUID user=admit(actor,tenant,scope);
        // The same file fence is used by attach/publish/metadata state mutations.
        UUID locked=jdbc.query("SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE",
            rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,fileId);
        if(locked==null)throw new SecurityException("Media unavailable");
        var found=jdbc.query("""
            SELECT f.id,s.storage_key,f.size_bytes,f.sha256 FROM crm.file_object f
            JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
            WHERE f.tenant_id=? AND f.id=? AND (
            """+scopeSql(scope)+") AND "+CLEAN+" AND s.state='ACTIVE' AND s.encrypted_format_version=0",
            rs->rs.next()?new FileAttachmentService.VerifiedRead(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getString(4)):null,
            tenant,fileId,user);
        if(found==null)throw new SecurityException("Media unavailable");
        return found;
    }
}

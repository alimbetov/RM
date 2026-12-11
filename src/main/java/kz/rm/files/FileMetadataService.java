package kz.rm.files;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** FILES-R1.0A: internal metadata only, no bytes, no owner attachment or public download. */
@Service
class FileMetadataService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    FileMetadataService(JdbcTemplate jdbc,TenantAuthorization authorization){
        this.jdbc=jdbc;this.authorization=authorization;
    }

    @Transactional
    FileUploadIntent begin(UUID actor,UUID tenant,String mime,long declaredSize,String requestKey) {
        rejectReservedDerivativeKey(requestKey);
        return beginClassified(actor,tenant,mime,declaredSize,requestKey,"INTERNAL");
    }

    @Transactional
    FileUploadIntent beginMedia(UUID actor,UUID tenant,String mime,long declaredSize,String requestKey) {
        rejectReservedDerivativeKey(requestKey);
        authorization.requireForCommand(actor,tenant,DomainPermission.CATALOG_WRITE);
        if(!List.of("image/png","image/jpeg").contains(mime==null?"":mime))
            throw new IllegalArgumentException("Catalog media MIME is not allowed");
        return beginClassified(actor,tenant,mime,declaredSize,requestKey,"BUSINESS_PUBLIC_CANDIDATE");
    }

    static boolean derivativeKey(String key){return key!=null&&key.startsWith("QRIMG_");}
    private static void rejectReservedDerivativeKey(String key){
        if(derivativeKey(key))throw new IllegalArgumentException("Reserved derivative request key");
    }
    @Transactional
    FileUploadIntent beginDerivative(UUID actor,UUID tenant,long size,String key){
        if(key==null||!key.matches("QRIMG_V2_[0-9a-f]{48}"))
            throw new IllegalArgumentException("Invalid trusted derivative key");
        authorization.requireForCommand(actor,tenant,DomainPermission.CATALOG_WRITE);
        return beginClassified(actor,tenant,"image/png",size,key,"INTERNAL");
    }

    private FileUploadIntent beginClassified(UUID actor,UUID tenant,String mime,long declaredSize,String requestKey,String classification) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_UPLOAD);
        if(mime==null || !List.of("image/jpeg","image/png","image/webp","application/pdf").contains(mime))
            throw new IllegalArgumentException("File MIME is not allowed");
        long max=mime.startsWith("image/")?20L*1024*1024:25L*1024*1024;
        if(declaredSize<1 || declaredSize>max)
            throw new IllegalArgumentException("File size exceeds policy");
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("Invalid upload request key");
        // Replays are only metadata-idempotent in R1.0A; concurrent races are
        // enforced by UNIQUE and are qualified for deterministic replay in R1.0B.
        var found=jdbc.query("""
            SELECT id,mime_type,size_bytes,state,scan_status,uploaded_by,content_class
            FROM crm.file_object WHERE tenant_id=? AND request_key=?
            """,(rs,n)->new Existing(rs.getObject(1,UUID.class),rs.getString(2),
                    rs.getLong(3),rs.getString(4),rs.getString(5),
                    rs.getObject(6,UUID.class),rs.getString(7)),tenant,requestKey);
        if(!found.isEmpty()){
            Existing e=found.getFirst();
            if(requestKey.matches("report-[0-9a-f-]{36}-XLSX") || !e.mime().equals(mime) || e.size()!=declaredSize || !actor.equals(e.uploadedBy()) || !classification.equals(e.classification()))
                throw new IllegalArgumentException("Upload request key reused with different identity or payload");
            return new FileUploadIntent(e.id(),e.state(),e.scanStatus(),e.mime(),e.size());
        }
        if(requestKey.matches("report-[0-9a-f-]{36}-XLSX"))throw new IllegalArgumentException("Reserved report request key");
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.file_object
              (tenant_id,id,mime_type,size_bytes,state,created_at,uploaded_by,request_key,scan_status,content_class)
            VALUES (?,?,?,?,'STAGED',?,?,?,'NOT_SCANNED',?)
            """,tenant,id,mime,declaredSize,Timestamp.from(Instant.now()),actor,requestKey,classification);
        return new FileUploadIntent(id,"STAGED","NOT_SCANNED",mime,declaredSize);
    }

    @Transactional
    FileUploadIntent ownStaged(UUID actor,UUID tenant,UUID fileId) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_READ);
        if(fileId==null)throw new IllegalArgumentException("File ID required");
        return jdbc.query("""
            SELECT id,mime_type,size_bytes,state,scan_status
            FROM crm.file_object
            WHERE tenant_id=? AND id=? AND uploaded_by=? AND state='STAGED'
              AND (request_key IS NULL OR substring(request_key,1,6)<>'QRIMG_')
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Draft file not found");
                return new FileUploadIntent(rs.getObject(1,UUID.class),rs.getString(4),
                        rs.getString(5),rs.getString(2),rs.getLong(3));
            },tenant,fileId,actor);
    }

    /** Short admission transaction; never lock IAM rows while streaming or scanning. */
    @Transactional
    FileUploadIntent requireUpload(UUID actor,UUID tenant,UUID fileId) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_UPLOAD);
        if(fileId==null)throw new IllegalArgumentException("File ID required");
        return jdbc.query("""
            SELECT id,state,scan_status,mime_type,size_bytes
            FROM crm.file_object WHERE tenant_id=? AND id=? AND uploaded_by=?
              AND (request_key IS NULL OR substring(request_key,1,6)<>'QRIMG_')
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Upload intent not found");
                return new FileUploadIntent(rs.getObject(1,UUID.class),rs.getString(2),
                        rs.getString(3),rs.getString(4),rs.getLong(5));
            },tenant,fileId,actor);
    }


    private static final java.time.Duration CLAIM_TTL=java.time.Duration.ofMinutes(15);

    record UploadClaim(FileUploadIntent intent,UUID token) {
        boolean alreadyAvailable(){return token==null;}
    }
    private record Locked(String state,String scanStatus,String mime,long size,
                          UUID uploader,String checksum,UUID token,String classification,String requestKey) {}

    /**
     * Serializable per-file admission with a durable claim. No transaction spans IO.
     * The token is never exposed to a transport caller.
     */
    @Transactional
    UploadClaim claim(UUID actor,UUID tenant,UUID fileId) {
        return claimInternal(actor,tenant,fileId,false,null);
    }

    @Transactional
    UploadClaim claimDerivative(UUID actor,UUID tenant,UUID fileId){
        authorization.requireForCommand(actor,tenant,DomainPermission.CATALOG_WRITE);
        return claimInternal(actor,tenant,fileId,true,null);
    }

    /** HTTP length is checked under the file lock, before any processing claim is written. */
    @Transactional
    UploadClaim claimWithLength(UUID actor,UUID tenant,UUID fileId,long contentLength) {
        return claimInternal(actor,tenant,fileId,false,contentLength);
    }

    private UploadClaim claimInternal(UUID actor,UUID tenant,UUID fileId,boolean derivative,Long contentLength) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_UPLOAD);
        if(fileId==null)throw new IllegalArgumentException("File ID required");
        var r=jdbc.query("""
            SELECT state,scan_status,mime_type,size_bytes,uploaded_by,sha256,
                   processing_token,processing_started_at,content_class,request_key
              FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Upload intent not found");
                return new ClaimRow(rs.getString(1),rs.getString(2),rs.getString(3),
                        rs.getLong(4),rs.getObject(5,UUID.class),rs.getString(6),
                        rs.getObject(7,UUID.class),
                        rs.getTimestamp(8)==null?null:rs.getTimestamp(8).toInstant(),rs.getString(9),rs.getString(10));
            },tenant,fileId);
        if(derivative!=derivativeKey(r.requestKey())||
            (derivative&&!r.requestKey().startsWith("QRIMG_V2_")))
            throw new SecurityException("Trusted derivative upload required");
        if(!actor.equals(r.uploader()))throw new SecurityException("Only original uploader may finalize");
        if("CONFIDENTIAL".equals(r.classification()))throw new SecurityException("REPORT_TRUSTED_UPLOAD_REQUIRED");
        if("BUSINESS_PUBLIC_CANDIDATE".equals(r.classification()))
            authorization.requireForCommand(actor,tenant,DomainPermission.CATALOG_WRITE);
        if(contentLength!=null && contentLength.longValue()!=r.size())
            throw new IllegalArgumentException("Binary length does not match upload intent");
        FileUploadIntent intent=new FileUploadIntent(fileId,r.state(),r.scanStatus(),r.mime(),r.size());
        if("AVAILABLE".equals(r.state()) && "CLEAN".equals(r.scanStatus()))
            return new UploadClaim(intent,null);
        if(!"STAGED".equals(r.state())
                || (!"NOT_SCANNED".equals(r.scanStatus()) && !"SCANNING".equals(r.scanStatus())))
            throw new FileUploadConflict("FILE_UPLOAD_NOT_ELIGIBLE");
        Instant now=Instant.now();
        if("SCANNING".equals(r.scanStatus())
                && (r.started()==null || !r.started().isBefore(now.minus(CLAIM_TTL))))
            throw new IllegalStateException("File upload already processing");
        UUID token=UUID.randomUUID();
        int updated=jdbc.update("""
                UPDATE crm.file_object
                   SET processing_token=?,processing_started_at=?,scan_status='SCANNING',
                       row_version=row_version+1
                 WHERE tenant_id=? AND id=? AND state='STAGED'
                """,token,Timestamp.from(now),tenant,fileId);
        if(updated!=1)throw new IllegalStateException("File processing claim raced");
        return new UploadClaim(intent,token);
    }
    private record ClaimRow(String state,String scanStatus,String mime,long size,
                            UUID uploader,String checksum,UUID token,Instant started,String classification,String requestKey) {}

    /** Release only one's own claim. Stale workers cannot touch a newer claim. */
    @Transactional
    void release(UUID actor,UUID tenant,UUID fileId,UUID token) {
        if(token==null)return;
        jdbc.update("""
                UPDATE crm.file_object
                   SET processing_token=NULL,processing_started_at=NULL,
                       scan_status='NOT_SCANNED',row_version=row_version+1
                 WHERE tenant_id=? AND id=? AND uploaded_by=? AND state='STAGED'
                   AND scan_status='SCANNING' AND processing_token=?
                """,tenant,fileId,actor,token);
    }

    @Transactional
    void rejectInfected(UUID actor,UUID tenant,UUID fileId,UUID token) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_UPLOAD);
        int changed=jdbc.update("""
                UPDATE crm.file_object
                   SET state='REJECTED',scan_status='INFECTED',
                       processing_token=NULL,processing_started_at=NULL,
                       row_version=row_version+1
                 WHERE tenant_id=? AND id=? AND uploaded_by=? AND state='STAGED'
                   AND scan_status='SCANNING' AND processing_token=?
                """,tenant,fileId,actor,token);
        if(changed!=1)throw new IllegalStateException("Upload claim lost before malware rejection");
    }

    /** Final commit is fenced to the exact worker and includes fresh IAM admission. */
    @Transactional
    FileUploadIntent finalizeClean(UUID actor,UUID tenant,UUID fileId,UUID token,
                                   FileStoragePort.Staged staged,String finalKey) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_UPLOAD);
        var locked=jdbc.query("""
                SELECT state,scan_status,mime_type,size_bytes,uploaded_by,sha256,
                       processing_token,content_class,request_key
                  FROM crm.file_object
                 WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->{
                    if(!rs.next())throw new IllegalArgumentException("File not found");
                    return new Locked(rs.getString(1),rs.getString(2),rs.getString(3),
                            rs.getLong(4),rs.getObject(5,UUID.class),rs.getString(6),
                            rs.getObject(7,UUID.class),rs.getString(8),rs.getString(9));
                },tenant,fileId);
        if("BUSINESS_PUBLIC_CANDIDATE".equals(locked.classification())||derivativeKey(locked.requestKey()))
            authorization.requireForCommand(actor,tenant,DomainPermission.CATALOG_WRITE);
        if(staged.cryptoVersion()!=0 || "CONFIDENTIAL".equals(locked.classification()))
            throw new SecurityException("REPORT_TRUSTED_UPLOAD_REQUIRED");
        if(!actor.equals(locked.uploader()) || !"STAGED".equals(locked.state())
                || !"SCANNING".equals(locked.scanStatus()) || token==null
                || !token.equals(locked.token())
                || !locked.mime().equals(staged.detectedMime())
                || locked.size()!=staged.sizeBytes())
            throw new IllegalStateException("Upload claim expired or metadata changed");
        Integer previous=jdbc.queryForObject("""
            SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?
            """,Integer.class,tenant,fileId);
        if(previous==null || previous!=0)
            throw new IllegalStateException("File storage pointer already exists");
        jdbc.update("""
            INSERT INTO crm.file_storage(tenant_id,file_id,provider,storage_key,state,encrypted_format_version)
            VALUES (?,?,?,?, 'ACTIVE',?)
            """,tenant,fileId,staged.key().startsWith("rustfs/")?"RUSTFS":"LOCAL",
                finalKey,staged.cryptoVersion());
        int changed=jdbc.update("""
            UPDATE crm.file_object
               SET state='AVAILABLE',scan_status='CLEAN',sha256=?,completed_at=?,
                   processing_token=NULL,processing_started_at=NULL,
                   row_version=row_version+1
             WHERE tenant_id=? AND id=? AND state='STAGED'
               AND scan_status='SCANNING' AND processing_token=?
            """,staged.sha256(),Timestamp.from(Instant.now()),tenant,fileId,token);
        if(changed!=1)throw new IllegalStateException("Upload claim changed during commit");
        return new FileUploadIntent(fileId,"AVAILABLE","CLEAN",locked.mime(),locked.size());
    }

    /** File is not logically available if its persisted blob is missing or corrupted. */
    @Transactional
    void quarantineIntegrityFailure(UUID tenant,UUID fileId,String activeKey) {
        jdbc.update("""
            UPDATE crm.file_object SET state='REJECTED',scan_status='ERROR',
                row_version=row_version+1
            WHERE tenant_id=? AND id=? AND state='AVAILABLE' AND scan_status='CLEAN'
              AND (?='' OR EXISTS (
                SELECT 1 FROM crm.file_storage s
                WHERE s.tenant_id=? AND s.file_id=? AND s.storage_key=?))
            """,tenant,fileId,activeKey,tenant,fileId,activeKey);
    }
    private record Existing(UUID id,String mime,long size,String state,
                            String scanStatus,UUID uploadedBy,String classification) {}
}

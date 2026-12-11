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

/**
 * Synthetic-only CRM_CUSTOMER attachment metadata. Content read requires verified FILES and CRM owner permissions; production
 * still requires real scanner and deployment admission.
 */
@Service
class FileAttachmentService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final FileOwnerAccessPort owner;

    FileAttachmentService(JdbcTemplate jdbc,TenantAuthorization authorization,
                          FileOwnerAccessPort owner) {
        this.jdbc=jdbc;this.authorization=authorization;this.owner=owner;
    }

    @Transactional
    UUID attachCustomer(UUID actor,UUID tenant,UUID fileId,UUID customerId,String purpose) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_ATTACH);
        if(fileId==null || customerId==null || purpose==null
                || !purpose.matches("[A-Z][A-Z0-9_]{2,47}"))
            throw new IllegalArgumentException("Invalid attachment parameters");
        owner.requireCustomerModify(actor,tenant,customerId);
        // FILES file lock serializes concurrent retries and detach with attach.
        var file=jdbc.query("""
                SELECT state,scan_status,content_class,request_key
                  FROM crm.file_object
                 WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->{
                    if(!rs.next())throw new IllegalArgumentException("File not found");
                    return new FileState(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4));
                },tenant,fileId);
        if(!"AVAILABLE".equals(file.state()) || !"CLEAN".equals(file.scan())
                || !"INTERNAL".equals(file.classification()) || FileMetadataService.derivativeKey(file.requestKey()))
            throw new SecurityException("File unavailable for restricted attachment");
        Integer galleryHistory=jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_catalog_public_variant
                WHERE tenant_id=? AND (original_file_id=? OR derivative_file_id=?)
                """,Integer.class,tenant,fileId,fileId);
        if(galleryHistory!=null&&galleryHistory>0)throw new SecurityException("Catalog image cannot become a CRM attachment");
        Integer storage=jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_storage
                WHERE tenant_id=? AND file_id=? AND state='ACTIVE'
                """,Integer.class,tenant,fileId);
        if(storage==null || storage!=1)throw new IllegalStateException("Active blob missing");
        if(jdbc.queryForObject("""
            SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?
                AND owner_type IN ('CRM_CUSTOMER_AVATAR','CRM_CONTACT_AVATAR','IAM_EMPLOYEE_AVATAR')
            """,Long.class,tenant,fileId)>0)throw new SecurityException("Avatar file cannot become a document");
        // Multiple owners are disallowed until a verified per-attachment
        // classification policy is in place. Prevent cross-object disclosure.
        Integer foreignLinks=jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment
                 WHERE tenant_id=? AND file_id=? AND detached_at IS NULL
                   AND (owner_type<>'CRM_CUSTOMER' OR owner_id<>?)
                """,Integer.class,tenant,fileId,customerId);
        if(foreignLinks!=null && foreignLinks>0)
            throw new SecurityException("File already bound to another owner");
        List<UUID> existing=jdbc.query("""
                SELECT id FROM crm.file_attachment
                WHERE tenant_id=? AND file_id=? AND owner_type='CRM_CUSTOMER'
                      AND owner_id=? AND purpose=? AND detached_at IS NULL
                """,(rs,n)->rs.getObject(1,UUID.class),tenant,fileId,customerId,purpose);
        if(!existing.isEmpty())return existing.getFirst();
        UUID id=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.file_attachment
                 (tenant_id,id,file_id,owner_type,owner_id,purpose,created_at,created_by)
                VALUES (?,?,?,'CRM_CUSTOMER',?,?,?,?)
                """,tenant,id,fileId,customerId,purpose,Timestamp.from(Instant.now()),actor);
        return id;
    }

    @Transactional
    void detachCustomer(UUID actor,UUID tenant,UUID attachmentId) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_DETACH);
        if(attachmentId==null)throw new IllegalArgumentException("Attachment ID required");
        var link=jdbc.query("""
                SELECT owner_type,owner_id,file_id FROM crm.file_attachment
                 WHERE tenant_id=? AND id=?
                """,rs->{
                    if(!rs.next())throw new IllegalArgumentException("Attachment not found");
                    return new OwnerLink(rs.getString(1),rs.getObject(2,UUID.class),
                            rs.getObject(3,UUID.class));
                },tenant,attachmentId);
        if(!"CRM_CUSTOMER".equals(link.type()))
            throw new SecurityException("Attachment belongs to a different domain");
        owner.requireCustomerModify(actor,tenant,link.ownerId());
        jdbc.queryForObject("""
                SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE
                """,UUID.class,tenant,link.fileId());
        jdbc.update("""
                UPDATE crm.file_attachment
                   SET detached_at=?,detached_by=?
                 WHERE tenant_id=? AND id=? AND detached_at IS NULL
                """,Timestamp.from(Instant.now()),actor,tenant,attachmentId);
    }

    @Transactional
    List<FileAttachmentSummary> listCustomer(UUID actor,UUID tenant,UUID customerId,int limit) {
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_READ);
        if(customerId==null || limit<1 || limit>100)
            throw new IllegalArgumentException("Customer and limit 1..100 required");
        owner.requireCustomerRead(actor,tenant,customerId);
        return jdbc.query("""
                SELECT a.id,a.file_id,a.purpose,f.mime_type,f.size_bytes,a.created_at
                  FROM crm.file_attachment a
                  JOIN crm.file_object f ON f.tenant_id=a.tenant_id AND f.id=a.file_id
                 WHERE a.tenant_id=? AND a.owner_type='CRM_CUSTOMER'
                   AND a.owner_id=? AND a.detached_at IS NULL
                   AND f.state='AVAILABLE' AND f.scan_status='CLEAN'
                   AND f.content_class='INTERNAL'
                 ORDER BY a.created_at DESC,a.id DESC LIMIT ?
                """,(rs,n)->new FileAttachmentSummary(rs.getObject(1,UUID.class),
                    rs.getObject(2,UUID.class),customerId,rs.getString(3),
                    rs.getString(4),rs.getLong(5),rs.getTimestamp(6).toInstant()),
                    tenant,customerId,limit);
    }

    private void avatarAccess(UUID actor,UUID tenant,AvatarOwner type,UUID ownerId,boolean modify){
        if(type==null || ownerId==null)throw new IllegalArgumentException("Avatar owner required");
        if(type==AvatarOwner.EMPLOYEE){
            authorization.requireEmployeeAvatarAccess(actor,tenant,ownerId,modify);
        }else{
            authorization.requireForCommand(actor,tenant,DomainPermission.FILES_READ);
            owner.requireAvatarAccess(actor,tenant,ownerId,type==AvatarOwner.CONTACT,modify);
        }
    }

    @Transactional
    AvatarReference avatar(kz.rm.iam.VerifiedActor verified,UUID tenant,AvatarOwner type,UUID ownerId){
        if(type==AvatarOwner.EMPLOYEE)authorization.fenceEmployeeAvatarAccounts(verified,ownerId);
        UUID actor=verified.userId();
        avatarAccess(actor,tenant,type,ownerId,false);
        // Return the reference even if bytes are unavailable, so the owner
        // may replace/remove it. Binary admission independently fails closed.
        return currentAvatar(tenant,type,ownerId);
    }

    @Transactional
    AvatarReference changeAvatar(kz.rm.iam.VerifiedActor verified,UUID tenant,AvatarOwner type,UUID ownerId,UUID fileId,long expectedVersion){
        if(type==AvatarOwner.EMPLOYEE)authorization.fenceEmployeeAvatarAccounts(verified,ownerId);
        UUID actor=verified.userId();
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_ATTACH);
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_DETACH);
        avatarAccess(actor,tenant,type,ownerId,true);
        var old=currentAvatar(tenant,type,ownerId);
        if(expectedVersion<0 || expectedVersion!=old.rowVersion())throw new GalleryConflict("AVATAR_STALE_ATTACHMENT");
        var ids=new java.util.TreeSet<UUID>();
        if(old.fileId()!=null)ids.add(old.fileId());
        if(fileId!=null)ids.add(fileId);
        for(UUID id:ids){
            UUID lock=jdbc.query("SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE",
                rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,id);
            if(lock==null)throw new SecurityException("Avatar file unavailable");
        }
        if(fileId!=null){
            if(!avatarAvailable(tenant,fileId))throw new SecurityException("Avatar file unavailable");
            UUID uploader=jdbc.queryForObject("SELECT uploaded_by FROM crm.file_object WHERE tenant_id=? AND id=?",UUID.class,tenant,fileId);
            long history=jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",Long.class,tenant,fileId);
            long other=jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?
                    AND (owner_type<>? OR owner_id<>? OR purpose<>'AVATAR')
                """,Long.class,tenant,fileId,type.storageType(),ownerId);
            if(other>0 || (history==0 && !actor.equals(uploader)))throw new SecurityException("Avatar owner mismatch");
            if(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_catalog_public_variant
                WHERE tenant_id=? AND (original_file_id=? OR derivative_file_id=?)
                """,Long.class,tenant,fileId,fileId)>0)throw new SecurityException("Catalog file cannot become an avatar");
        }
        if(java.util.Objects.equals(old.fileId(),fileId))return old;
        if(old.attachmentId()!=null && jdbc.update("""
            UPDATE crm.file_attachment SET detached_at=?,detached_by=?
            WHERE tenant_id=? AND id=? AND detached_at IS NULL
            """,Timestamp.from(Instant.now()),actor,tenant,old.attachmentId())!=1)
            throw new GalleryConflict("AVATAR_STALE_ATTACHMENT");
        if(fileId==null)return currentAvatar(tenant,type,ownerId);
        jdbc.update("""
            INSERT INTO crm.file_attachment
                (tenant_id,id,file_id,owner_type,owner_id,purpose,created_at,created_by)
            VALUES (?,?,?,?,?,'AVATAR',?,?)
            """,tenant,UUID.randomUUID(),fileId,type.storageType(),ownerId,Timestamp.from(Instant.now()),actor);
        return currentAvatar(tenant,type,ownerId);
    }

    private AvatarReference currentAvatar(UUID tenant,AvatarOwner type,UUID ownerId){
        // Owner fence protects the entire history. Attach and detach are durable
        // transitions; timestamps and random UUID ordering cannot reset revision.
        long version=jdbc.queryForObject("""
            SELECT COUNT(*)+COUNT(detached_at) FROM crm.file_attachment
            WHERE tenant_id=? AND owner_type=? AND owner_id=? AND purpose='AVATAR'
            """,Long.class,tenant,type.storageType(),ownerId);
        var rows=jdbc.query("""
            SELECT a.id,a.file_id,f.mime_type FROM crm.file_attachment a
            JOIN crm.file_object f ON f.tenant_id=a.tenant_id AND f.id=a.file_id
            WHERE a.tenant_id=? AND a.owner_type=? AND a.owner_id=? AND a.purpose='AVATAR'
              AND a.detached_at IS NULL
            """,(rs,n)->new AvatarReference(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),version),
            tenant,type.storageType(),ownerId);
        if(rows.size()>1)throw new IllegalStateException("Multiple active avatars");
        return rows.isEmpty()?AvatarReference.empty(version):rows.getFirst();
    }

    private boolean avatarAvailable(UUID tenant,UUID file){
        return Boolean.TRUE.equals(jdbc.query("""
            SELECT f.mime_type,f.size_bytes,f.request_key
            FROM crm.file_object f JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
            WHERE f.tenant_id=? AND f.id=? AND f.content_class='INTERNAL'
              AND f.state='AVAILABLE' AND f.scan_status='CLEAN' AND f.sha256 IS NOT NULL
              AND s.state='ACTIVE' AND s.encrypted_format_version=0
            """,rs->rs.next() && java.util.Set.of("image/png","image/jpeg","image/webp").contains(rs.getString(1))
                && rs.getLong(2)>0 && rs.getLong(2)<=5L*1024*1024
                && !FileMetadataService.derivativeKey(rs.getString(3)),tenant,file));
    }

    record VerifiedRead(UUID fileId,String key,long size,String sha256) {}

    @Transactional
    VerifiedRead authorizeCustomerBinaryRead(UUID actor,UUID tenant,UUID attachmentId) {
        return authorizeBinary(actor,tenant,attachmentId,false,null);
    }

    /** Short OIDC HTTP admission. Never hold this transaction across storage IO. */
    @Transactional
    VerifiedRead authorizeOidcHttpAttachmentRead(kz.rm.iam.VerifiedActor actor,UUID tenant,UUID attachmentId){
        if(actor==null || actor.isNativeSession())throw new SecurityException("Verified OIDC actor required");
        var before=authorizeBinary(actor.userId(),tenant,attachmentId,false,null);
        // Preserve CRM owner -> FILES row lock order, as for attach/detach.
        jdbc.queryForObject("SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE",
            UUID.class,tenant,before.fileId());
        var current=authorizeBinary(actor.userId(),tenant,attachmentId,false,null);
        if(!before.equals(current))throw new SecurityException("Attachment changed");
        return current;
    }

    @Transactional
    VerifiedRead authorizeNativeAttachmentRead(kz.rm.iam.VerifiedActor actor,UUID tenant,UUID attachmentId,UUID employeeHint){
        if(employeeHint!=null)authorization.fenceEmployeeAvatarAccounts(actor,employeeHint);
        return authorizeBinary(actor.userId(),tenant,attachmentId,true,employeeHint);
    }

    private VerifiedRead authorizeBinary(UUID actor,UUID tenant,UUID attachmentId,boolean avatars,UUID employeeHint){
        authorization.requireForCommand(actor,tenant,DomainPermission.FILES_READ);
        if(attachmentId==null)throw new IllegalArgumentException("Attachment required");
        var record=jdbc.query("""
                SELECT a.owner_type,a.owner_id,f.id,f.size_bytes,f.sha256,
                       f.state,f.scan_status,f.content_class,
                       s.storage_key,s.encrypted_format_version,a.purpose
                FROM crm.file_attachment a
                JOIN crm.file_object f ON f.tenant_id=a.tenant_id AND f.id=a.file_id
                JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
                WHERE a.tenant_id=? AND a.id=? AND a.detached_at IS NULL
                  AND s.state='ACTIVE'
                """,rs->{
                    if(!rs.next())throw new IllegalArgumentException("Attachment unavailable");
                    return new ContentLink(rs.getString(1),rs.getObject(2,UUID.class),
                            rs.getObject(3,UUID.class),rs.getLong(4),rs.getString(5),
                            rs.getString(6),rs.getString(7),rs.getString(8),
                            rs.getString(9),rs.getInt(10),rs.getString(11));
                },tenant,attachmentId);
        // Hint is not authority. Do not acquire a newly discovered account lock
        // after workspace admission; reject inconsistent owner scope instead.
        UUID actualEmployee="IAM_EMPLOYEE_AVATAR".equals(record.ownerType())?record.ownerId():null;
        if(avatars && !java.util.Objects.equals(employeeHint,actualEmployee))
            throw new SecurityException("Attachment owner changed");
        if("CRM_CUSTOMER".equals(record.ownerType())){
            owner.requireCustomerRead(actor,tenant,record.ownerId());
        }else{
            AvatarOwner type=AvatarOwner.fromStorageType(record.ownerType());
            if(!avatars || type==null || !"AVATAR".equals(record.purpose()))
                throw new SecurityException("Owner type not permitted");
            avatarAccess(actor,tenant,type,record.ownerId(),false);
            if(!avatarAvailable(tenant,record.fileId()))throw new SecurityException("Avatar unavailable");
        }
        if(!"AVAILABLE".equals(record.state()) || !"CLEAN".equals(record.scan())
                || !"INTERNAL".equals(record.classification()) || record.cryptoVersion()!=0
                || record.sha()==null)
            throw new SecurityException("Unavailable or non-plaintext binary content");
        return new VerifiedRead(record.fileId(),record.key(),record.size(),record.sha());
    }
    private record ContentLink(String ownerType,UUID ownerId,UUID fileId,
                               long size,String sha,String state,String scan,
                               String classification,String key,int cryptoVersion,String purpose) {}

    private record FileState(String state,String scan,String classification,String requestKey) {}
    private record OwnerLink(String type,UUID ownerId,UUID fileId) {}
}

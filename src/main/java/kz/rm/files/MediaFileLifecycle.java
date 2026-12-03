package kz.rm.files;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.NativeSessionService;
import kz.rm.iam.TenantAuthorization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.util.UUID;

/** Terminal deletion, not unlinking: preserve historical references and fail closed. */
@Service
public class MediaFileLifecycle {
    public record References(long attachments,long activeAttachments,long gallerySources,
                             long galleryDerivatives,long reportIntents){}
    public record Deletion(UUID fileId,String state,long rowVersion){}
    private record Row(UUID uploader,String classification,String requestKey,String state,
                       long version,UUID processingToken){}
    private record Pointer(String key,String state,int cryptoVersion){}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final NativeSessionService sessions;
    private final FileStoragePort storage;
    private final TransactionTemplate transactions;

    MediaFileLifecycle(JdbcTemplate jdbc,TenantAuthorization authorization,NativeSessionService sessions,
                       FileStoragePort storage,PlatformTransactionManager manager){
        this.jdbc=jdbc;this.authorization=authorization;this.sessions=sessions;
        this.storage=storage;this.transactions=new TransactionTemplate(manager);
    }
    private static void noTransaction(){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Deletion IO requires independent transactions");
    }
    private Row lock(UUID tenant,UUID file){
        return jdbc.query("""
            SELECT uploaded_by,content_class,request_key,state,row_version,processing_token
            FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE
            """,rs->rs.next()?new Row(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getLong(5),rs.getObject(6,UUID.class)):null,tenant,file);
    }
    private long count(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
    private References references(UUID tenant,UUID file){
        return new References(
            count("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",tenant,file),
            count("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=? AND detached_at IS NULL",tenant,file),
            count("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND original_file_id=?",tenant,file),
            count("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND derivative_file_id=?",tenant,file),
            reportReferences(tenant,file));
    }
    private long reportReferences(UUID tenant,UUID file){
        // 0235 is PostgreSQL-only; H2 smoke has no report publication schema.
        // Never treat a missing relation or a failed query on PostgreSQL as zero.
        String database=jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
            connection->connection.getMetaData().getDatabaseProductName());
        if("H2".equals(database))return 0;
        return count("SELECT count(*) FROM reporting.int_report_file_intent WHERE tenant_id=? AND file_id=?",tenant,file);
    }
    private static void requireUnreferenced(References r){
        if(r.attachments()>0||r.gallerySources()>0||r.galleryDerivatives()>0||r.reportIntents()>0)
            throw new GalleryConflict("FILE_REFERENCED");
    }
    private void requireUser(UUID user,UUID tenant,Row row){
        authorization.requireForCommand(user,tenant,DomainPermission.FILES_READ);
        authorization.requireForCommand(user,tenant,DomainPermission.FILES_DELETE);
        if(row==null||!user.equals(row.uploader())||FileMetadataService.derivativeKey(row.requestKey())||
            !java.util.Set.of("INTERNAL","BUSINESS_PUBLIC_CANDIDATE").contains(row.classification()))
            throw new SecurityException("File unavailable for deletion");
        if("BUSINESS_PUBLIC_CANDIDATE".equals(row.classification()))
            authorization.requireForCommand(user,tenant,DomainPermission.CATALOG_WRITE);
    }
    public References inspect(String token,UUID tenant,UUID file){
        return sessions.withActor(token,a->{
            authorization.requireForCommand(a.userId(),tenant,DomainPermission.FILES_DELETE);
            var row=lock(tenant,file);requireUser(a.userId(),tenant,row);
            return references(tenant,file);
        });
    }
    public Deletion delete(String token,UUID tenant,UUID file,long expectedVersion)throws IOException{
        noTransaction();
        Deletion admitted=sessions.withActor(token,a->{
            authorization.requireForCommand(a.userId(),tenant,DomainPermission.FILES_DELETE);
            Row row=lock(tenant,file);requireUser(a.userId(),tenant,row);
            return begin(tenant,file,row,expectedVersion);
        });
        if("DELETED".equals(admitted.state()))return admitted;
        // After admission commits the file is terminally inaccessible.
        // Completion is recovery work, not a new authorization grant.
        return finish(tenant,file);
    }

    private Deletion begin(UUID tenant,UUID file,Row row,long expected){
        requireUnreferenced(references(tenant,file));
        if("DELETED".equals(row.state())||"DELETING".equals(row.state()))
            return new Deletion(file,row.state(),row.version());
        if(expected<0||expected!=row.version())throw new GalleryConflict("FILE_STALE_VERSION");
        if(!java.util.Set.of("AVAILABLE","REJECTED").contains(row.state())||row.processingToken()!=null)
            throw new GalleryConflict("FILE_NOT_DELETABLE");
        Pointer p=pointer(tenant,file);
        if(p!=null&&(p.cryptoVersion()!=0||!"ACTIVE".equals(p.state())||ReportStorageKey.encrypted(p.key())))
            throw new SecurityException("Storage lifecycle is not admitted");
        if("AVAILABLE".equals(row.state())&&p==null)throw new GalleryConflict("FILE_STORAGE_UNAVAILABLE");
        jdbc.update("UPDATE crm.file_object SET state='DELETING',row_version=row_version+1 WHERE tenant_id=? AND id=?",tenant,file);
        if(p!=null)jdbc.update("UPDATE crm.file_storage SET state='DELETING' WHERE tenant_id=? AND file_id=?",tenant,file);
        return new Deletion(file,"DELETING",row.version()+1);
    }
    private Pointer pointer(UUID tenant,UUID file){
        return jdbc.query("SELECT storage_key,state,encrypted_format_version FROM crm.file_storage WHERE tenant_id=? AND file_id=?",
            rs->rs.next()?new Pointer(rs.getString(1),rs.getString(2),rs.getInt(3)):null,tenant,file);
    }
    Deletion finish(UUID tenant,UUID file)throws IOException{
        noTransaction();
        Deletion admitted=transactions.execute(status->{
            Row row=lock(tenant,file);
            if(row==null||!java.util.Set.of("DELETING","DELETED").contains(row.state())||
                !java.util.Set.of("INTERNAL","BUSINESS_PUBLIC_CANDIDATE").contains(row.classification()))
                throw new SecurityException("No durable deletion admission");
            requireUnreferenced(references(tenant,file));
            Pointer p=pointer(tenant,file);
            if(p!=null&&(p.cryptoVersion()!=0||!"DELETING".equals(p.state())||ReportStorageKey.encrypted(p.key())))
                throw new SecurityException("Storage deletion not admitted");
            return new Deletion(file,row.state(),row.version());
        });
        if("DELETED".equals(admitted.state()))return admitted;
        // File namespace is fenced by DELETING; upload/attachment/approval require
        // STAGED/AVAILABLE. Never delete encrypted report objects.
        var keys=storage.listKeys(tenant,file);
        for(String key:keys){
            String local=tenant+"/"+file+"/";
            if(!(key.startsWith(local)||key.startsWith("rustfs/"+local))||ReportStorageKey.encrypted(key))
                throw new IOException("Unsafe deletion namespace");
        }
        Pointer p=pointer(tenant,file);
        if(p!=null){
            String local=tenant+"/"+file+"/";
            if(!(p.key().startsWith(local)||p.key().startsWith("rustfs/"+local)))
                throw new IOException("Unsafe storage pointer");
            storage.delete(p.key());
            if(storage.exists(p.key()))throw new IOException("Blob deletion not confirmed");
        }
        for(String key:keys){
            storage.delete(key);
            if(storage.exists(key))throw new IOException("Blob deletion not confirmed");
        }
        return transactions.execute(status->{
            Row row=lock(tenant,file);
            if("DELETED".equals(row.state()))return new Deletion(file,"DELETED",row.version());
            if(!"DELETING".equals(row.state()))throw new GalleryConflict("FILE_CHANGED");
            requireUnreferenced(references(tenant,file));
            jdbc.update("DELETE FROM crm.file_storage WHERE tenant_id=? AND file_id=? AND state='DELETING' AND encrypted_format_version=0",tenant,file);
            if(pointer(tenant,file)!=null)throw new GalleryConflict("FILE_CHANGED");
            jdbc.update("UPDATE crm.file_object SET state='DELETED',row_version=row_version+1 WHERE tenant_id=? AND id=? AND state='DELETING'",tenant,file);
            return new Deletion(file,"DELETED",row.version()+1);
        });
    }
}

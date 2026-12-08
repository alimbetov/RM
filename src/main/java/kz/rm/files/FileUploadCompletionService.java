package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import kz.rm.iam.VerifiedActor;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Function;

/**
 * Fenced uploads: short DB claim before IO, fresh admission before final commit.
 * Native session actors never escape their own transaction. Binary transport
 * remains qualification-only; this is not a production activation.
 */
@Service
public class FileUploadCompletionService {
    public static final long MAX_TRANSPORT_BYTES=25L*1024*1024;
    private final FileMetadataService metadata;
    private final FileStoragePort storage;
    private final FileScanPort scanner;
    private final JdbcTemplate jdbc;
    private final NativeSessionService sessions;

    FileUploadCompletionService(FileMetadataService metadata,
                                FileStoragePort storage,FileScanPort scanner,
                                JdbcTemplate jdbc,NativeSessionService sessions) {
        this.metadata=metadata;this.storage=storage;this.scanner=scanner;this.jdbc=jdbc;
        this.sessions=sessions;
    }

    private interface Admission {
        <T> T execute(Function<UUID,T> command);
    }

    /** Existing OIDC service contract is unchanged, including its legacy replay. */
    public FileUploadIntent acceptAndComplete(VerifiedActor actor,UUID tenant,UUID fileId,
                                               InputStream binary) throws IOException {
        if(actor==null)throw new SecurityException("Verified actor required");
        return complete(new Admission(){
            public <T> T execute(Function<UUID,T> command){return command.apply(actor.userId());}
        },tenant,fileId,binary,null,false);
    }

    /** OIDC HTTP, unlike the legacy internal service, requires exact body replay. */
    public FileUploadIntent acceptOidcHttp(VerifiedActor actor,UUID tenant,UUID fileId,
                                         long contentLength,InputStream binary) throws IOException {
        requireNoTransaction();
        if(actor==null || actor.isNativeSession())throw new SecurityException("Verified OIDC actor required");
        if(contentLength<1 || contentLength>MAX_TRANSPORT_BYTES || binary==null)
            throw new IllegalArgumentException("Invalid binary length");
        return complete(new Admission(){
            public <T> T execute(Function<UUID,T> command){return command.apply(actor.userId());}
        },tenant,fileId,binary,contentLength,false);
    }

    /** No ambient transaction: neither streaming nor scanning may hold IAM locks. */
    public FileUploadIntent acceptNative(String sessionToken,UUID tenant,UUID fileId,
                                         long contentLength,InputStream binary) throws IOException {
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Native binary IO requires independent transactions");
        if(contentLength<1 || contentLength>MAX_TRANSPORT_BYTES || binary==null)
            throw new IllegalArgumentException("Invalid binary length");
        return complete(new Admission(){
            public <T> T execute(Function<UUID,T> command){
                return sessions.withActor(sessionToken,a->command.apply(a.userId()));
            }
        },tenant,fileId,binary,contentLength,false);
    }

    // Only the sanitizer calls these package-private boundaries.
    FileUploadIntent acceptDerived(VerifiedActor actor,UUID tenant,UUID fileId,byte[] png) throws IOException{
        if(actor==null)throw new SecurityException("Verified actor required");
        requireNoTransaction();
        return complete(new Admission(){
            public <T> T execute(Function<UUID,T> command){return command.apply(actor.userId());}
        },tenant,fileId,new java.io.ByteArrayInputStream(png),null,true);
    }
    FileUploadIntent acceptNativeDerived(String token,UUID tenant,UUID fileId,byte[] png) throws IOException{
        requireNoTransaction();
        return complete(new Admission(){
            public <T> T execute(Function<UUID,T> command){return sessions.withActor(token,a->command.apply(a.userId()));}
        },tenant,fileId,new java.io.ByteArrayInputStream(png),(long)png.length,true);
    }
    private static void requireNoTransaction(){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Binary IO requires independent transactions");
    }
    private FileMetadataService.UploadClaim claim(UUID user,UUID tenant,UUID file,boolean derivative){
        return derivative?metadata.claimDerivative(user,tenant,file):metadata.claim(user,tenant,file);
    }

    private record Claimed(UUID uploader,FileMetadataService.UploadClaim claim){}

    private FileUploadIntent complete(Admission admission,UUID tenant,UUID fileId,
                                       InputStream binary,Long nativeLength,boolean derivative) throws IOException {
        boolean nativeUpload=nativeLength!=null;
        Claimed admitted=admission.execute(user->{
            var claim=nativeUpload&&!derivative?metadata.claimWithLength(user,tenant,fileId,nativeLength):claim(user,tenant,fileId,derivative);
            if(nativeUpload && nativeLength.longValue()!=claim.intent().declaredSizeBytes())
                throw new IllegalArgumentException("Binary length does not match upload intent");
            return new Claimed(user,claim);
        });
        var claim=admitted.claim();
        FileUploadIntent draft=claim.intent();
        if(claim.alreadyAvailable()) {
            var persisted=stored(tenant,fileId);
            if(persisted!=null && (persisted.version()!=0 || ReportStorageKey.encrypted(persisted.key())))
                throw new SecurityException("REPORT_TRUSTED_UPLOAD_REQUIRED");
            if(persisted==null || !storage.matches(persisted.key(),persisted.size(),persisted.sha())) {
                metadata.quarantineIntegrityFailure(tenant,fileId,
                        persisted==null?"":persisted.key());
                throw new IOException("Persisted file integrity failed");
            }
            if(nativeUpload||derivative){
                // A changed body may not be acknowledged as an exact retry.
                requireExactBody(binary,persisted.size(),persisted.sha());
                return admission.execute(user->{
                    requireSameUploader(admitted,user);
                    var current=claim(user,tenant,fileId,derivative);
                    if(!current.alreadyAvailable()||!persisted.equals(stored(tenant,fileId)))
                        throw new IllegalStateException("File changed during replay");
                    return current.intent();
                });
            }
            return draft;
        }
        UUID token=claim.token();
        FileStoragePort.Staged staged=null;
        String finalKey=null;
        boolean committed=false;
        try {
            if(binary==null)throw new IllegalArgumentException("Binary stream required");
            staged=storage.stage(tenant,fileId,binary,draft.declaredSizeBytes(),draft.mimeType());
            FileScanPort.Verdict verdict=scanner.scan(staged.key());
            if(verdict==FileScanPort.Verdict.INFECTED) {
                admission.execute(user->{
                    requireSameUploader(admitted,user);
                    metadata.rejectInfected(user,tenant,fileId,token);return null;
                });
                throw new IOException("File scan reported infected content");
            }
            if(verdict!=FileScanPort.Verdict.CLEAN)
                throw new IOException("File scanner unavailable or inconclusive");
            finalKey=storage.promote(tenant,fileId,staged);
            if(!storage.matches(finalKey,staged.sizeBytes(),staged.sha256()))
                throw new IOException("Promoted content integrity failed");
            var candidate=staged;
            var key=finalKey;
            FileUploadIntent result=admission.execute(user->{
                requireSameUploader(admitted,user);
                return metadata.finalizeClean(user,tenant,fileId,token,candidate,key);
            });
            committed=true;
            return result;
        } finally {
            if(!committed) {
                if(staged!=null)try {storage.delete(staged.key());}catch(IOException ignored){}
                // A Native final transaction may have committed even if the
                // client observed an exception. Never delete a potentially
                // referenced immutable blob; durable recovery owns reclamation.
                // A promoted candidate is retained for fenced recovery on all transports.
                try {metadata.release(admitted.uploader(),tenant,fileId,token);}
                catch(RuntimeException unavailable){/* fenced durable recovery */}
            }
        }
    }

    private static void requireSameUploader(Claimed admitted,UUID current){
        if(!admitted.uploader().equals(current))throw new SecurityException("Upload actor changed");
    }

    private Stored stored(UUID tenant,UUID fileId){
        return jdbc.query("""
            SELECT s.storage_key,f.size_bytes,f.sha256,s.encrypted_format_version
              FROM crm.file_object f JOIN crm.file_storage s
                ON s.tenant_id=f.tenant_id AND s.file_id=f.id
             WHERE f.tenant_id=? AND f.id=? AND s.state='ACTIVE'
            """,rs->rs.next()?new Stored(rs.getString(1),rs.getLong(2),
                    rs.getString(3),rs.getInt(4)):null,tenant,fileId);
    }

    private static void requireExactBody(InputStream binary,long size,String sha) throws IOException {
        if(size<1 || size>MAX_TRANSPORT_BYTES || sha==null || !sha.matches("[0-9a-f]{64}"))
            throw new IOException("Invalid stored binary metadata");
        MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException unavailable){throw new IOException("Digest unavailable",unavailable);}
        byte[] buffer=new byte[64*1024];
        long remaining=size;
        while(remaining>0){
            int n=binary.read(buffer,0,(int)Math.min(remaining,buffer.length));
            if(n<0)throw new IllegalArgumentException("Upload replay length mismatch");
            if(n==0)continue;
            digest.update(buffer,0,n);remaining-=n;
        }
        if(binary.read()!=-1 || !MessageDigest.isEqual(digest.digest(),HexFormat.of().parseHex(sha)))
            throw new IllegalArgumentException("Upload replay content mismatch");
    }

    private record Stored(String key,long size,String sha,int version){}
}

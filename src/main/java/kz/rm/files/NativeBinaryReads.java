package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Function;

/** Buffer exact verified bytes outside DB locks; re-admit before HTTP response. */
@Service
public class NativeBinaryReads {
    private final NativeSessionService sessions;
    private final EnterpriseMediaLibrary library;
    private final FileAttachmentService attachments;
    private final FileStoragePort storage;
    private final FileMetadataService metadata;
    private final JdbcTemplate jdbc;
    NativeBinaryReads(NativeSessionService sessions,EnterpriseMediaLibrary library,
                      FileAttachmentService attachments,FileStoragePort storage,
                      FileMetadataService metadata,JdbcTemplate jdbc){
        this.sessions=sessions;this.library=library;this.attachments=attachments;
        this.storage=storage;this.metadata=metadata;this.jdbc=jdbc;
    }
    public byte[] media(String token,UUID tenant,EnterpriseMediaLibrary.Scope scope,UUID id) throws IOException{
        return read(token,tenant,java.util.Set.of(),a->library.authorizeRead(a,tenant,scope,id));
    }
    public byte[] customer(String token,UUID tenant,UUID attachmentId) throws IOException{
        // Tenant-scoped immutable owner hint, never returned to the caller.
        // Session admission locks participants in canonical UUID order.
        UUID employee=jdbc.query("""
            SELECT owner_id FROM crm.file_attachment WHERE tenant_id=? AND id=?
                AND owner_type='IAM_EMPLOYEE_AVATAR' AND purpose='AVATAR' AND detached_at IS NULL
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,attachmentId);
        return read(token,tenant,employee==null?java.util.Set.of():java.util.Set.of(employee),a->{
            var ref=attachments.authorizeNativeAttachmentRead(a,tenant,attachmentId,employee);
            // CRM owner lock precedes the FILES row lock, as in attach/detach.
            jdbc.queryForObject("SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE",
                UUID.class,tenant,ref.fileId());
            var current=attachments.authorizeNativeAttachmentRead(a,tenant,attachmentId,employee);
            if(!ref.equals(current))throw new SecurityException("Attachment changed");
            return current;
        });
    }
    private byte[] read(String token,UUID tenant,java.util.Set<UUID> participants,Function<VerifiedActor,FileAttachmentService.VerifiedRead> admit) throws IOException{
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Native read requires independent transactions");
        var before=sessions.withActorAndAccounts(token,participants,admit);
        if(before.size()<1||before.size()>FileUploadCompletionService.MAX_TRANSPORT_BYTES||
            before.sha256()==null||!before.sha256().matches("[0-9a-f]{64}"))
            throw new IOException("Invalid binary metadata");
        var buffer=new BoundedHttpBinaryBuffer((int)before.size());
        try{storage.streamVerified(tenant,before.fileId(),before.key(),buffer);}
        catch(IllegalStateException overflow){
            metadata.quarantineIntegrityFailure(tenant,before.fileId(),before.key());
            throw new IOException("Binary response exceeds expected size",overflow);
        }
        byte[] bytes=buffer.toByteArray();
        byte[] digest;
        try{digest=MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException unavailable){throw new IOException("Digest unavailable",unavailable);}
        if(bytes.length!=before.size()||!MessageDigest.isEqual(digest,HexFormat.of().parseHex(before.sha256()))){
            metadata.quarantineIntegrityFailure(tenant,before.fileId(),before.key());
            throw new IOException("Binary integrity verification failed");
        }
        var after=sessions.withActorAndAccounts(token,participants,admit);
        if(!before.equals(after))throw new SecurityException("Binary authorization changed");
        return bytes;
    }
}

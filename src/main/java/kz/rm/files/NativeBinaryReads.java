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
        return read(token,tenant,a->library.authorizeRead(a,tenant,scope,id));
    }
    public byte[] customer(String token,UUID tenant,UUID attachmentId) throws IOException{
        return read(token,tenant,a->{
            var ref=attachments.authorizeNativeAttachmentRead(a.userId(),tenant,attachmentId);
            // CRM owner lock precedes the FILES row lock, as in attach/detach.
            jdbc.queryForObject("SELECT id FROM crm.file_object WHERE tenant_id=? AND id=? FOR UPDATE",
                UUID.class,tenant,ref.fileId());
            var current=attachments.authorizeNativeAttachmentRead(a.userId(),tenant,attachmentId);
            if(!ref.equals(current))throw new SecurityException("Attachment changed");
            return current;
        });
    }
    private byte[] read(String token,UUID tenant,Function<VerifiedActor,FileAttachmentService.VerifiedRead> admit) throws IOException{
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Native read requires independent transactions");
        var before=sessions.withActor(token,admit);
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
        var after=sessions.withActor(token,admit);
        if(!before.equals(after))throw new SecurityException("Binary authorization changed");
        return bytes;
    }
}

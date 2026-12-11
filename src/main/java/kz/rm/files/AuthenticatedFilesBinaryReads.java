package kz.rm.files;

import kz.rm.iam.VerifiedActor;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Trusted binary read. HTTP callers receive bounded verified bytes only after
 * fresh admission. The existing internal streaming contract is retained.
 */
@Service
public class AuthenticatedFilesBinaryReads {
    private final FileAttachmentService attachments;
    private final FileStoragePort storage;
    private final FileMetadataService metadata;

    AuthenticatedFilesBinaryReads(FileAttachmentService attachments,
                                  FileStoragePort storage,FileMetadataService metadata){
        this.attachments=attachments;this.storage=storage;this.metadata=metadata;
    }
    /** Buffered OIDC HTTP boundary: no response bytes escape before re-admission. */
    public byte[] readCustomerAttachmentForHttp(VerifiedActor actor,UUID tenant,UUID attachmentId) throws IOException {
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("OIDC read requires independent transactions");
        if(actor==null || actor.isNativeSession())throw new SecurityException("Verified OIDC actor required");
        var before=attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachmentId);
        if(before.size()<1 || before.size()>FileUploadCompletionService.MAX_TRANSPORT_BYTES ||
            before.sha256()==null || !before.sha256().matches("[0-9a-f]{64}"))
            throw new IOException("Invalid binary metadata");
        // Retain existing missing/corrupt object quarantine behavior. An IOException
        // (including unavailable storage) is not treated as proof of corruption.
        if(!storage.matches(before.key(),before.size(),before.sha256())){
            metadata.quarantineIntegrityFailure(tenant,before.fileId(),before.key());
            throw new IOException("File integrity verification failed");
        }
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
        if(bytes.length!=before.size() || !MessageDigest.isEqual(digest,HexFormat.of().parseHex(before.sha256()))){
            metadata.quarantineIntegrityFailure(tenant,before.fileId(),before.key());
            throw new IOException("Binary integrity verification failed");
        }
        var after=attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachmentId);
        if(!before.equals(after))throw new SecurityException("Binary authorization changed");
        return bytes;
    }

    public long copyCustomerAttachment(VerifiedActor actor,UUID tenant,
                                       UUID attachmentId,OutputStream sink) throws IOException {
        if(actor==null)throw new SecurityException("Verified actor required");
        if(sink==null)throw new IllegalArgumentException("Download sink required");
        var ref=attachments.authorizeCustomerBinaryRead(actor.userId(),tenant,attachmentId);
        if(!storage.matches(ref.key(),ref.size(),ref.sha256())) {
            metadata.quarantineIntegrityFailure(tenant,ref.fileId(),ref.key());
            throw new IOException("File integrity verification failed");
        }
        storage.streamVerified(tenant,ref.fileId(),ref.key(),sink);
        return ref.size();
    }
}

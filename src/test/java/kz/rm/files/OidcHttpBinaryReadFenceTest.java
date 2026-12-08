package kz.rm.files;

import kz.rm.iam.VerifiedActor;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class OidcHttpBinaryReadFenceTest {
    final UUID tenant=UUID.randomUUID(), attachment=UUID.randomUUID(), file=UUID.randomUUID();
    final VerifiedActor actor=mock(VerifiedActor.class);
    final FileAttachmentService attachments=mock(FileAttachmentService.class);
    final FileStoragePort storage=mock(FileStoragePort.class);
    final FileMetadataService metadata=mock(FileMetadataService.class);
    final AuthenticatedFilesBinaryReads reads=new AuthenticatedFilesBinaryReads(attachments,storage,metadata);
    final byte[] bytes={1,2,3};
    FileAttachmentService.VerifiedRead ref() throws Exception {
        return new FileAttachmentService.VerifiedRead(file,"fixture",bytes.length,
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
    void stream(byte[] content)throws Exception{
        when(storage.matches(eq("fixture"),eq((long)bytes.length),anyString())).thenReturn(true);
        doAnswer(inv->{inv.<OutputStream>getArgument(3).write(content);return null;})
            .when(storage).streamVerified(eq(tenant),eq(file),eq("fixture"),any(OutputStream.class));
    }
    @Test void returnsExactBytesOnlyAfterSecondAdmission()throws Exception{
        when(attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachment)).thenReturn(ref());
        stream(bytes);
        assertArrayEquals(bytes,reads.readCustomerAttachmentForHttp(actor,tenant,attachment));
        var order=inOrder(attachments,storage);
        order.verify(attachments).authorizeOidcHttpAttachmentRead(actor,tenant,attachment);
        order.verify(storage).streamVerified(eq(tenant),eq(file),eq("fixture"),any(OutputStream.class));
        order.verify(attachments).authorizeOidcHttpAttachmentRead(actor,tenant,attachment);
    }
    @Test void revokeAtSecondAdmissionRejectsBufferedResponse()throws Exception{
        when(attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachment)).thenReturn(ref())
            .thenThrow(new SecurityException("Access denied"));
        stream(bytes);
        assertThrows(SecurityException.class,()->reads.readCustomerAttachmentForHttp(actor,tenant,attachment));
        verifyNoInteractions(metadata);
    }
    @Test void changedReferenceAfterIoRejectsResponse()throws Exception{
        var original=ref();
        when(attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachment)).thenReturn(original)
            .thenReturn(new FileAttachmentService.VerifiedRead(file,"different",original.size(),original.sha256()));
        stream(bytes);
        assertThrows(SecurityException.class,()->reads.readCustomerAttachmentForHttp(actor,tenant,attachment));
    }
    @Test void changedBytesFailIntegrityWithoutReturningContent()throws Exception{
        when(attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachment)).thenReturn(ref());
        stream(new byte[]{1,2,4});
        assertThrows(IOException.class,()->reads.readCustomerAttachmentForHttp(actor,tenant,attachment));
        verify(metadata).quarantineIntegrityFailure(tenant,file,"fixture");
        verify(attachments,times(1)).authorizeOidcHttpAttachmentRead(actor,tenant,attachment);
    }
    @Test void storageUnavailableIsNotQuarantinedAsCorruption()throws Exception{
        when(attachments.authorizeOidcHttpAttachmentRead(actor,tenant,attachment)).thenReturn(ref());
        when(storage.matches(eq("fixture"),eq((long)bytes.length),anyString())).thenThrow(new IOException("unavailable"));
        assertThrows(IOException.class,()->reads.readCustomerAttachmentForHttp(actor,tenant,attachment));
        verifyNoInteractions(metadata);
    }
}

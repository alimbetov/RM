package kz.rm.files;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.http.BusinessHttpPage;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/files")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class EnterpriseMediaController {
    private final NativeSessionService sessions;
    private final EnterpriseMediaLibrary library;
    private final NativeBinaryReads reads;
    private final MediaFileLifecycle lifecycle;
    public EnterpriseMediaController(NativeSessionService sessions,EnterpriseMediaLibrary library,NativeBinaryReads reads,MediaFileLifecycle lifecycle){
        this.sessions=sessions;this.library=library;this.reads=reads;this.lifecycle=lifecycle;
    }
    @PostMapping("/media/upload-intents")
    public FileUploadIntent begin(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody FileMetadataController.Begin body){
        return sessions.withActor(NativeSessionCookie.require(request),a->library.begin(a,tenantId,body.mimeType(),body.declaredSizeBytes(),body.requestKey()));
    }
    @GetMapping("/media")
    public BusinessHttpPage<EnterpriseMediaLibrary.Entry> search(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(defaultValue="CATALOG_MEDIA") EnterpriseMediaLibrary.Scope scope,
        @RequestParam(required=false) UUID fileId,@RequestParam(required=false) @Size(max=64) String mimeType,
        @RequestParam(required=false) FileObject.State state,
        @RequestParam(defaultValue="0") @Min(0) @Max(10000) int page,
        @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->library.search(a,tenantId,scope,fileId,mimeType,state,page,size));
    }
    @GetMapping(value="/media/{fileId}/content",produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> content(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID fileId,
        @RequestParam(defaultValue="CATALOG_MEDIA") EnterpriseMediaLibrary.Scope scope) throws IOException{
        return binary(reads.media(NativeSessionCookie.require(request),tenantId,scope,fileId));
    }
    @GetMapping(value="/customer-attachments/{attachmentId}/content",produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> customer(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID attachmentId) throws IOException{
        return binary(reads.customer(NativeSessionCookie.require(request),tenantId,attachmentId));
    }
    public record DeleteMedia(@NotNull @PositiveOrZero Long expectedVersion){}
    @GetMapping("/media/{fileId}/references")
    public MediaFileLifecycle.References references(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID fileId){
        return lifecycle.inspect(NativeSessionCookie.require(request),tenantId,fileId);
    }
    @PostMapping("/media/{fileId}/delete")
    public MediaFileLifecycle.Deletion delete(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID fileId,@Valid @RequestBody DeleteMedia body)throws IOException{
        return lifecycle.delete(NativeSessionCookie.require(request),tenantId,fileId,body.expectedVersion());
    }
    private static ResponseEntity<byte[]> binary(byte[] bytes){
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(bytes.length).header(HttpHeaders.CONTENT_DISPOSITION,"attachment")
            .header(HttpHeaders.CACHE_CONTROL,"no-store").header("X-Content-Type-Options","nosniff").body(bytes);
    }
}

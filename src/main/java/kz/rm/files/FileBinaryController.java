package kz.rm.files;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.OidcActorResolver;
import kz.rm.iam.VerifiedActor;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.UUID;

/** Qualification-only binary transport; deliberately no transaction across IO. */
@RestController
@RequestMapping("/api/v1/binary/tenants/{tenantId}")
@ConditionalOnProperty(name={"rm.security.oidc.enabled","rm.security.binary.qualification-enabled"},havingValue="true")
public class FileBinaryController {
    private final OidcActorResolver identity;
    private final FileUploadCompletionService uploads;
    private final AuthenticatedFilesBinaryReads reads;
    private final CatalogPublicProductMedia media;
    private final AuthenticatedFilesCommands commands;

    public FileBinaryController(OidcActorResolver identity,FileUploadCompletionService uploads,
            AuthenticatedFilesBinaryReads reads,CatalogPublicProductMedia media,AuthenticatedFilesCommands commands) {
        this.identity=identity;this.uploads=uploads;this.reads=reads;this.media=media;this.commands=commands;
    }

    public record Begin(@NotBlank @Pattern(regexp="image/jpeg|image/png|image/webp|application/pdf") String mimeType,
            @NotNull @Positive @Max(26214400) Long declaredSizeBytes,
            @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record PublishImage(@NotNull UUID sourceFileId,@NotNull @Min(0) @Max(19) Integer sortOrder,
            @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey,
            @NotNull @AssertTrue Boolean sellerApproved) {}

    private VerifiedActor actor(Jwt jwt) {
        if(jwt==null)throw new SecurityException("Bearer required");
        return identity.resolve(jwt.getTokenValue());
    }

    @PostMapping(value="/files/upload-intents",consumes=MediaType.APPLICATION_JSON_VALUE)
    public FileUploadIntent begin(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID tenantId,
            @Valid @RequestBody Begin body) {
        return commands.begin(actor(jwt),tenantId,body.mimeType(),body.declaredSizeBytes(),body.requestKey());
    }

    @PutMapping(value="/files/upload-intents/{fileId}/content",consumes=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public FileUploadIntent upload(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID tenantId,
            @PathVariable UUID fileId,HttpServletRequest request) throws IOException {
        long length=request.getContentLengthLong();
        if(length<1 || length>26214400)throw new IllegalArgumentException("Invalid binary length");
        var actor=actor(jwt);
        try(var input=request.getInputStream()) {
            return uploads.acceptAndComplete(actor,tenantId,fileId,input);
        }
    }

    @GetMapping("/files/customer-attachments/{attachmentId}/content")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID tenantId,
            @PathVariable UUID attachmentId) throws IOException {
        var sink=new BoundedHttpBinaryBuffer(26214400);
        long size=reads.copyCustomerAttachment(actor(jwt),tenantId,attachmentId,sink);
        if(size!=sink.size())throw new IOException("Binary length mismatch");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment")
                .header(HttpHeaders.CACHE_CONTROL,"no-store")
                .header("X-Content-Type-Options","nosniff").body(sink.toByteArray());
    }

    @PostMapping(value="/catalog/items/{itemId}/public-images",consumes=MediaType.APPLICATION_JSON_VALUE)
    public CatalogPublicProductMedia.Image publish(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID tenantId,
            @PathVariable UUID itemId,@Valid @RequestBody PublishImage body) throws IOException {
        return media.publishSanitized(actor(jwt),tenantId,itemId,body.sourceFileId(),body.sortOrder(),
                body.requestKey(),body.sellerApproved());
    }

    @DeleteMapping("/catalog/public-images/{publicRef}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID tenantId,
            @PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef) {
        media.revoke(actor(jwt),tenantId,publicRef);
    }
}

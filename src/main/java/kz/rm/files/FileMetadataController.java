package kz.rm.files;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Qualification-only REST adapter. Authorization and invariants remain in existing services. */
@RestController
@RequestMapping(ApiRoutes.FILES)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class FileMetadataController {
    private final NativeSessionService sessions;
    private final AuthenticatedFilesCommands commands;
    private final AuthenticatedFilesQueries queries;
    private final AuthenticatedFilesAttachments attachments;
    private final FileUploadCompletionService completion;
    public FileMetadataController(NativeSessionService sessions,AuthenticatedFilesCommands commands,AuthenticatedFilesQueries queries,AuthenticatedFilesAttachments attachments,FileUploadCompletionService completion) {
        this.sessions=sessions;
        this.commands=commands;
        this.queries=queries;
        this.attachments=attachments;
        this.completion=completion;
    }

    public record Begin(@NotBlank @Pattern(regexp="image/jpeg|image/png|image/webp|application/pdf") String mimeType,@NotNull @Positive @Max(26214400) Long declaredSizeBytes,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Attach(@NotNull UUID fileId,@NotNull UUID customerId,@NotBlank @Pattern(regexp="[A-Z][A-Z0-9_]{2,47}") String purpose) {}
    public record AttachmentId(UUID attachmentId) {}

    @PostMapping("/upload-intents")
    public FileUploadIntent begin(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Begin body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.begin(a,tenantId,body.mimeType(),body.declaredSizeBytes(),body.requestKey()));
    }

    @GetMapping("/upload-intents/{fileId}")
    public FileUploadIntent staged(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID fileId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.ownStaged(a,tenantId,fileId));
    }

    @PutMapping(value=ApiRoutes.UPLOAD_CONTENT,consumes="application/octet-stream")
    public FileUploadIntent upload(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID fileId) throws java.io.IOException {
        long length=request.getContentLengthLong();
        if(length<1 || length>FileUploadCompletionService.MAX_TRANSPORT_BYTES)
            throw new IllegalArgumentException("Invalid binary length");
        try(var stream=request.getInputStream()){
            return completion.acceptNative(NativeSessionCookie.require(request),tenantId,fileId,length,stream);
        }
    }

    public record AvatarChange(UUID fileId,@NotNull @PositiveOrZero Long expectedVersion,@NotNull Boolean remove) {}
    @GetMapping("/avatars/{ownerType}/{ownerId}")
    public AvatarReference avatar(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable AvatarOwner ownerType,@PathVariable UUID ownerId){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),
                ownerType==AvatarOwner.EMPLOYEE?Set.of(ownerId):Set.of(),
                a->attachments.avatar(a,tenantId,ownerType,ownerId));
    }
    @PutMapping("/avatars/{ownerType}/{ownerId}")
    public AvatarReference changeAvatar(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable AvatarOwner ownerType,@PathVariable UUID ownerId,@Valid @RequestBody AvatarChange body){
        if(body.remove()!=(body.fileId()==null))throw new IllegalArgumentException("Invalid avatar command");
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),
                ownerType==AvatarOwner.EMPLOYEE?Set.of(ownerId):Set.of(),a->attachments.changeAvatar(
                a,tenantId,ownerType,ownerId,body.fileId(),body.expectedVersion()));
    }

    @PostMapping("/customer-attachments")
    public AttachmentId attach(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Attach body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->new AttachmentId(attachments.attachCustomer(a,tenantId,body.fileId(),body.customerId(),body.purpose())));
    }

    @GetMapping("/customers/{customerId}/attachments")
    public List<FileAttachmentSummary> list(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId,@RequestParam(defaultValue="50") @Min(1) @Max(100) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->attachments.listCustomer(a,tenantId,customerId,limit));
    }

    @DeleteMapping("/customer-attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void detach(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID attachmentId) {
        sessions.withActor(NativeSessionCookie.require(request),a->{attachments.detachCustomer(a,tenantId,attachmentId);return null;});
    }

}

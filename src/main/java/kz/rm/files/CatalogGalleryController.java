package kz.rm.files;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiRoutes.GALLERY)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CatalogGalleryController {
    private final CatalogPublicProductMedia media;
    public CatalogGalleryController(CatalogPublicProductMedia media){this.media=media;}
    public record Add(@NotNull UUID sourceFileId,@NotNull @Min(0) @Max(19) Integer sortOrder,
        @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey,
        @NotBlank @Pattern(regexp="[0-9a-f]{64}") String expectedRevision,
        @NotNull @AssertTrue Boolean sellerApproved,UUID replaceImageId){}
    public record Reorder(@NotNull @Size(max=20) List<@NotNull UUID> imageIds,
        @NotBlank @Pattern(regexp="[0-9a-f]{64}") String expectedRevision,
        @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey){}
    public record Remove(@NotBlank @Pattern(regexp="[0-9a-f]{64}") String expectedRevision,
        @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey){}
    @GetMapping
    public CatalogPublicProductMedia.Gallery get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId){
        return media.gallery(NativeSessionCookie.require(request),tenantId,itemId);
    }
    @PostMapping(ApiRoutes.GALLERY_IMAGES)
    public CatalogPublicProductMedia.Gallery add(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Add body) throws IOException{
        return media.addNative(NativeSessionCookie.require(request),tenantId,itemId,body.sourceFileId(),body.sortOrder(),
            body.requestKey(),body.expectedRevision(),body.replaceImageId(),body.sellerApproved());
    }
    @PutMapping(ApiRoutes.GALLERY_ORDER)
    public CatalogPublicProductMedia.Gallery reorder(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Reorder body){
        return media.reorder(NativeSessionCookie.require(request),tenantId,itemId,body.imageIds(),body.expectedRevision(),body.requestKey());
    }
    @PostMapping(ApiRoutes.GALLERY_REMOVE)
    public CatalogPublicProductMedia.Gallery remove(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,
        @PathVariable UUID imageId,@Valid @RequestBody Remove body){
        return media.remove(NativeSessionCookie.require(request),tenantId,itemId,imageId,body.expectedRevision(),body.requestKey());
    }
}

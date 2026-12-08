package kz.rm.url;

import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Links are addresses, not authorization grants. Existing HTTP admission remains mandatory. */
@Component
public class FileUrlResolver {
    private final PublicUrlResolver urls;
    public FileUrlResolver(PublicUrlResolver urls) { this.urls = urls; }
    public URI beginUpload(UUID tenant) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.UPLOAD_INTENTS,tenant);
    }
    public URI beginMediaUpload(UUID tenant) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.MEDIA_INTENTS,tenant);
    }
    public URI beginBinaryUpload(UUID tenant) {
        return urls.resolve(ApiRoutes.BINARY_TENANTS+"/files"+ApiRoutes.UPLOAD_INTENTS,tenant);
    }
    public URI avatar(UUID tenant, kz.rm.files.AvatarOwner owner, UUID id) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.AVATAR,tenant,java.util.Objects.requireNonNull(owner).name(),id);
    }
    public URI attach(UUID tenant) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.ATTACHMENTS,tenant);
    }
    public URI detach(UUID tenant, UUID attachment) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.ATTACHMENT,tenant,attachment);
    }
    public URI customerAttachments(UUID tenant, UUID customer) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.CUSTOMER_ATTACHMENTS,tenant,customer);
    }
    public URI mediaLibrary(UUID tenant, kz.rm.files.EnterpriseMediaLibrary.Scope scope) {
        return org.springframework.web.util.UriComponentsBuilder.fromUri(urls.resolve(ApiRoutes.FILES+ApiRoutes.MEDIA,tenant))
            .queryParam("scope",java.util.Objects.requireNonNull(scope).name()).build(true).toUri();
    }
    public URI mediaReferences(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.MEDIA_REFERENCES,tenant,file);
    }
    public URI deleteMedia(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.FILES+ApiRoutes.MEDIA_DELETE,tenant,file);
    }
    public URI reportDetail(UUID tenant, UUID instance) {
        return urls.resolve(ApiRoutes.TENANTS+ApiRoutes.REPORT_DETAIL,tenant,instance);
    }
    public URI radarReports(UUID tenant) {
        return urls.resolve(ApiRoutes.TENANTS+ApiRoutes.RADAR_REPORTS,tenant);
    }
    public URI uploadIntent(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.FILES + ApiRoutes.UPLOAD_INTENT,tenant,file);
    }
    public URI binaryUpload(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.BINARY_TENANTS + "/files" + ApiRoutes.UPLOAD_CONTENT,tenant,file);
    }
    public URI binaryAttachment(UUID tenant, UUID attachment) {
        return urls.resolve(ApiRoutes.BINARY_TENANTS + "/files" + ApiRoutes.ATTACHMENT_CONTENT,tenant,attachment);
    }
    public URI upload(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.FILES + ApiRoutes.UPLOAD_CONTENT, tenant, file);
    }
    public URI attachment(UUID tenant, UUID attachment) {
        return urls.resolve(ApiRoutes.FILES + ApiRoutes.ATTACHMENT_CONTENT, tenant, attachment);
    }
    public URI media(UUID tenant, UUID file) {
        return urls.resolve(ApiRoutes.FILES + ApiRoutes.MEDIA_CONTENT, tenant, file);
    }
    public URI media(UUID tenant, UUID file, kz.rm.files.EnterpriseMediaLibrary.Scope scope) {
        java.util.Objects.requireNonNull(scope, "Media scope required");
        return org.springframework.web.util.UriComponentsBuilder.fromUri(media(tenant,file))
            .queryParam("scope",scope.name()).build(true).toUri();
    }
    public URI avatarAttachment(UUID tenant, UUID attachment) {
        return attachment(tenant,attachment);
    }
    public URI report(UUID tenant, UUID instance) {
        return urls.resolve(ApiRoutes.TENANTS + ApiRoutes.REPORT_CONTENT, tenant, instance);
    }
    public URI publicImage(String ref) {
        if (ref == null || !ref.matches("[A-Za-z0-9_-]{32}"))
            throw new IllegalArgumentException("Invalid public image reference");
        return urls.resolve(ApiRoutes.STOREFRONT + ApiRoutes.PUBLIC_IMAGE, ref);
    }
}

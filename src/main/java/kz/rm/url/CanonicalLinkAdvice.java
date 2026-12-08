package kz.rm.url;

import java.net.URI;
import java.util.Map;
import java.util.UUID;
import kz.rm.bootstrap.HealthController;
import kz.rm.files.EnterpriseMediaController;
import kz.rm.files.FileMetadataController;
import kz.rm.files.FileUploadIntent;
import kz.rm.files.NativeReportController;
import kz.rm.storefront.PublicStorefrontController;
import kz.rm.storefront.PublishedOfferCardQuery;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Additive navigation headers after the existing operation has admitted the actor.
 * No capability minting, arbitrary redirect, storage endpoint or DTO shape change. */
@ControllerAdvice(assignableTypes={HealthController.class, FileMetadataController.class,
    EnterpriseMediaController.class, NativeReportController.class, PublicStorefrontController.class})
public class CanonicalLinkAdvice implements ResponseBodyAdvice<Object> {
    private final PublicUrlResolver urls;
    private final FileUrlResolver files;
    private final BusinessUrlResolver business;

    public CanonicalLinkAdvice(PublicUrlResolver urls, FileUrlResolver files, BusinessUrlResolver business) {
        this.urls=urls;this.files=files;this.business=business;
    }

    @Override public boolean supports(MethodParameter returnType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        var headers=response.getHeaders();
        if (body instanceof HealthController.HealthResponse) {
            headers.set("X-RM-Public-Base",urls.baseUrl().toASCIIString());
            headers.set("X-RM-Api-Base",urls.apiBaseUrl().toASCIIString());
            headers.setCacheControl("no-store");
        } else if (body instanceof PublishedOfferCardQuery.PublicCard card) {
            // Only approved public projections from the admitted snapshot.
            link(headers,business.offer(card.publicRef()),"canonical");
            for (var image : card.images()) link(headers,files.publicImage(image.publicRef()),"preview");
        } else if (body instanceof NativeReportController.Card card) {
            UUID tenant=tenant(request);
            if(tenant!=null) {
                link(headers,files.report(tenant,card.instanceId()),"enclosure");
                headers.setCacheControl("no-store");
            }
        } else if (body instanceof FileUploadIntent intent && "STAGED".equals(intent.state())
                && "NOT_SCANNED".equals(intent.scanStatus())) {
            UUID tenant=tenant(request);
            if(tenant!=null) {
                link(headers,files.upload(tenant,intent.fileId()),"edit-media");
                headers.setCacheControl("no-store");
            }
        }
        return body;
    }

    private static UUID tenant(ServerHttpRequest request) {
        if (!(request instanceof ServletServerHttpRequest servlet)) return null;
        Object variables=servlet.getServletRequest().getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(variables instanceof Map<?,?> map) || !(map.get("tenantId") instanceof String value)) return null;
        return UUID.fromString(value);
    }

    private static void link(HttpHeaders headers, URI uri, String relation) {
        headers.add(HttpHeaders.LINK,"<"+uri.toASCIIString()+">; rel=\""+relation+"\"");
    }
}

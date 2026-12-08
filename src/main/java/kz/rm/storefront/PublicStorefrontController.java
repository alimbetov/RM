package kz.rm.storefront;

import kz.rm.url.ApiRoutes;

import jakarta.validation.constraints.*;
import kz.rm.files.CatalogPublicProductMedia;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;

/** Anonymous published projections only; no private originals or tenant lookup. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.SOURCE_REVIEWED,
    journeys={"PUBLIC_OFFER_CARD","PUBLIC_IMAGE_PROJECTION"})
@RestController
@RequestMapping(ApiRoutes.STOREFRONT)
@ConditionalOnProperty(name="rm.security.public-storefront.qualification-enabled",havingValue="true")
public class PublicStorefrontController {
    private final PublishedOfferCardQuery cards;
    private final CatalogPublicProductMedia media;
    public PublicStorefrontController(PublishedOfferCardQuery cards,CatalogPublicProductMedia media) {
        this.cards=cards;this.media=media;
    }

    @GetMapping(ApiRoutes.PUBLIC_OFFER)
    public ResponseEntity<PublishedOfferCardQuery.PublicCard> card(
            @PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,
            @RequestParam(defaultValue="ru") @Pattern(regexp="kk|ru|en|zh-Hans") String locale,
            @RequestParam(required=false) @Pattern(regexp="[0-9]{9}") String kato,
            @RequestParam(required=false) @Min(1) @Max(1000) Integer quantity) {
        if((kato==null)!=(quantity==null))throw new IllegalArgumentException("KATO and quantity must be paired");
        var card=kato==null?cards.findPublished(publicRef,locale):cards.findPublished(publicRef,locale,kato,quantity);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(card);
    }

    @GetMapping(ApiRoutes.PUBLIC_IMAGE)
    public ResponseEntity<byte[]> image(@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef) throws IOException {
        byte[] bytes=media.readPublished(publicRef);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CACHE_CONTROL,"no-store")
                .header("X-Content-Type-Options","nosniff").contentLength(bytes.length).body(bytes);
    }
}

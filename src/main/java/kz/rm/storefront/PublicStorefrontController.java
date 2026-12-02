package kz.rm.storefront;

import jakarta.validation.constraints.*;
import kz.rm.files.BoundedHttpBinaryBuffer;
import kz.rm.files.CatalogPublicProductMedia;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;

/** Anonymous published projections only; no private originals or tenant lookup. */
@RestController
@RequestMapping("/api/v1/public/storefront")
@ConditionalOnProperty(name="rm.security.public-storefront.qualification-enabled",havingValue="true")
public class PublicStorefrontController {
    private final PublishedOfferCardQuery cards;
    private final CatalogPublicProductMedia media;
    public PublicStorefrontController(PublishedOfferCardQuery cards,CatalogPublicProductMedia media) {
        this.cards=cards;this.media=media;
    }

    @GetMapping("/offers/{publicRef}")
    public ResponseEntity<PublishedOfferCardQuery.PublicCard> card(
            @PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,
            @RequestParam(defaultValue="ru") @Pattern(regexp="kk|ru|en|zh-Hans") String locale,
            @RequestParam(required=false) @Pattern(regexp="[0-9]{9}") String kato,
            @RequestParam(required=false) @Min(1) Integer quantity) {
        if((kato==null)!=(quantity==null))throw new IllegalArgumentException("KATO and quantity must be paired");
        var card=kato==null?cards.findPublished(publicRef,locale):cards.findPublished(publicRef,locale,kato,quantity);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(card);
    }

    @GetMapping("/images/{publicRef}")
    public ResponseEntity<byte[]> image(@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef) throws IOException {
        var sink=new BoundedHttpBinaryBuffer(20*1024*1024);
        long size=media.copyPublished(publicRef,sink);
        if(size!=sink.size())throw new IOException("Image length mismatch");
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CACHE_CONTROL,"no-store")
                .header("X-Content-Type-Options","nosniff").contentLength(size).body(sink.toByteArray());
    }
}

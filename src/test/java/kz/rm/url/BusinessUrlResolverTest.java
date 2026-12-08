package kz.rm.url;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import kz.rm.files.EnterpriseMediaLibrary;
import static org.junit.jupiter.api.Assertions.*;

class BusinessUrlResolverTest {
    private final PublicUrlResolver urls = new PublicUrlResolver(
        new RmUrlProperties("https","rm.example.kz",443,"/rm"));

    @Test void businessLinksUseConfiguredOrigin() {
        var links = new BusinessUrlResolver(urls);
        var tenant = UUID.randomUUID();
        var ref = "a".repeat(32);
        assertEquals("https://rm.example.kz/rm/api/v1/public/storefront/offers/"+ref,links.offer(ref).toString());
        assertEquals("/rm/api/v1/buyer/orders/by-qr/"+ref,links.buyerOrder(ref).getPath());
        assertEquals("/rm/api/v1/tenants/"+tenant+"/sales/orders/by-qr/"+ref,links.sellerOrder(tenant,ref).getPath());
        assertEquals("/rm/api/v1/public/communications/unsubscribe/"+"b".repeat(43),links.unsubscribe("b".repeat(43)).getPath());
        assertThrows(IllegalArgumentException.class,()->links.offer("../"));
        assertThrows(IllegalArgumentException.class,()->links.preferences("short"));
    }

    @Test void fileScopeIsExplicit() {
        var files = new FileUrlResolver(urls);
        var tenant = UUID.randomUUID();
        var file = UUID.randomUUID();
        var link = files.media(tenant,file,EnterpriseMediaLibrary.Scope.OWN_UPLOADS);
        assertEquals("scope=OWN_UPLOADS",link.getQuery());
        assertEquals(files.media(tenant,file).getPath(),link.getPath());
        assertEquals(files.attachment(tenant,file),files.avatarAttachment(tenant,file));
    }
}

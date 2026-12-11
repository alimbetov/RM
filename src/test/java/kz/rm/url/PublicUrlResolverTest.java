package kz.rm.url;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublicUrlResolverTest {
    @Test void hostnameSwitchPreservesFileRoutes() {
        var tenant = UUID.randomUUID();
        var file = UUID.randomUUID();
        var a = new FileUrlResolver(new PublicUrlResolver(new RmUrlProperties("https","rm.example.kz",443,"")));
        var b = new FileUrlResolver(new PublicUrlResolver(new RmUrlProperties("https","test.example.kz",8443,"/rm")));
        String suffix = "/api/v1/tenants/" + tenant + "/files/upload-intents/" + file + "/content";
        assertEquals("https://rm.example.kz" + suffix, a.upload(tenant,file).toString());
        assertEquals("https://test.example.kz:8443/rm" + suffix, b.upload(tenant,file).toString());
        assertEquals("/api/v1/tenants/" + tenant + "/files/media/" + file + "/content", a.media(tenant,file).getPath());
        assertEquals("/api/v1/tenants/" + tenant + "/files/customer-attachments/" + file + "/content", a.attachment(tenant,file).getPath());
        assertEquals("/api/v1/tenants/" + tenant + "/reports/" + file + "/content", a.report(tenant,file).getPath());
        assertEquals("/api/v1/public/storefront/images/" + "a".repeat(32), a.publicImage("a".repeat(32)).getPath());
    }

    @Test void canonicalHostnameAndLegacyOriginAreIndependentOfProfile() {
        var props=new RmUrlProperties("https","RM.Example.KZ",443,"/rm");
        var resolver=new PublicUrlResolver(props);
        assertEquals("rm.example.kz",props.hostname());
        assertEquals("https://rm.example.kz/rm",resolver.baseUrl().toString());
        assertEquals("https://rm.example.kz",UrlDeploymentGuard.canonicalNativeOrigin(resolver,""));
        assertEquals("https://rm.example.kz",UrlDeploymentGuard.canonicalNativeOrigin(resolver,"https://rm.example.kz"));
        assertThrows(IllegalStateException.class,()->UrlDeploymentGuard.canonicalNativeOrigin(resolver,"https://other.example.kz"));
        assertThrows(IllegalStateException.class,()->UrlDeploymentGuard.canonicalNativeOrigin(
            new PublicUrlResolver(new RmUrlProperties("http","localhost",8080,"")),"https://rm.example.kz"));
    }

    @Test void rejectsUnsafeConfigurationAndRoutes() {
        for (String host : new String[]{"https://evil.test","good.test@evil.test","good.test/path","bad..test","bad.test:443"})
            assertThrows(IllegalArgumentException.class, () -> new RmUrlProperties("https",host,443,""));
        assertThrows(IllegalArgumentException.class, () -> new RmUrlProperties("ftp","rm.test",443,""));
        assertThrows(IllegalArgumentException.class, () -> new RmUrlProperties("https","rm.test",0,""));
        assertThrows(IllegalArgumentException.class, () -> new RmUrlProperties("https","rm.test",443,"/../rm"));
        var resolver = new PublicUrlResolver(new RmUrlProperties("http","localhost",80,""));
        assertEquals("http://localhost", resolver.baseUrl().toString());
        for (String route : new String[]{"//evil.test","https://evil.test","/api/../file","/api/%2e%2e","/api?x=1"})
            assertThrows(IllegalArgumentException.class, () -> resolver.resolve(route));
        for (String route : new String[]{"/api/{id","/api/id}","/api/{}","/api/{bad-name}","/api/prefix{id}"})
            assertThrows(IllegalArgumentException.class, () -> resolver.resolve(route,"x"));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve("/api/{id}"));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve("/api/{id}","x","extra"));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve("/api/static","extra"));
        for (String value : new String[]{"../","a/b","%2f","a?b"})
            assertThrows(IllegalArgumentException.class, () -> resolver.resolve("/api/{id}",value));
    }
}

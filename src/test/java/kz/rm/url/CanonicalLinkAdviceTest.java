package kz.rm.url;

import java.util.Map;
import java.util.UUID;
import kz.rm.bootstrap.HealthController;
import kz.rm.files.FileUploadIntent;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import static org.junit.jupiter.api.Assertions.*;

class CanonicalLinkAdviceTest {
    private final PublicUrlResolver urls=new PublicUrlResolver(new RmUrlProperties("https","rm.example.kz",443,"/rm"));
    private final CanonicalLinkAdvice advice=new CanonicalLinkAdvice(urls,new FileUrlResolver(urls),new BusinessUrlResolver(urls));

    @Test void healthAndUploadIgnoreRequestHost() {
        var request=new MockHttpServletRequest();
        request.addHeader("Host","evil.example");
        request.addHeader("X-Forwarded-Host","evil.example");
        var tenant=UUID.randomUUID();
        var file=UUID.randomUUID();
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE,Map.of("tenantId",tenant.toString()));
        var health=new MockHttpServletResponse();
        var body=new HealthController.HealthResponse("UP","RM");
        assertSame(body,write(body,request,health));
        assertEquals("https://rm.example.kz/rm/api/v1",health.getHeader("X-RM-Api-Base"));
        var upload=new MockHttpServletResponse();
        var intent=new FileUploadIntent(file,"STAGED","NOT_SCANNED","image/png",12);
        assertSame(intent,write(intent,request,upload));
        assertEquals("<https://rm.example.kz/rm/api/v1/tenants/"+tenant+"/files/upload-intents/"+file+"/content>; rel=\"edit-media\"",upload.getHeader("Link"));
        var completed=new MockHttpServletResponse();
        write(new FileUploadIntent(file,"AVAILABLE","CLEAN","image/png",12),request,completed);
        assertNull(completed.getHeader("Link"));
    }

    @Test void strictDeploymentRejectsLocalAndOriginMismatch() {
        var local=new RmUrlProperties("http","localhost",8080,"");
        assertThrows(IllegalStateException.class,()->UrlDeploymentGuard.validate(local,new PublicUrlResolver(local),false,""));
        var p=new RmUrlProperties("https","rm.example.kz",443,"/rm");
        assertDoesNotThrow(()->UrlDeploymentGuard.validate(p,urls,true,""));
        assertDoesNotThrow(()->UrlDeploymentGuard.validate(p,urls,true,"https://rm.example.kz"));
        assertThrows(IllegalStateException.class,()->UrlDeploymentGuard.validate(p,urls,true,"https://other.example.kz"));
    }

    private Object write(Object body,MockHttpServletRequest request,MockHttpServletResponse response) {
        var out=new ServletServerHttpResponse(response);
        Object result=advice.beforeBodyWrite(body,null,MediaType.APPLICATION_JSON,null,new ServletServerHttpRequest(request),out);
        try { out.flush(); } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        return result;
    }
}

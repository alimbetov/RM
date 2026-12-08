package kz.rm.url;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.method.HandlerMethod;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApiOperationUrlResolverTest {
    @Test void checksRegisteredMethodAndExactVariableNames() {
        var urls=new PublicUrlResolver(new RmUrlProperties("https","test.example.kz",8443,"/rm"));
        var mapping=mock(RequestMappingHandlerMapping.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<RequestMappingHandlerMapping> provider=mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(mapping);
        String route="/api/v1/tenants/{tenantId}/sales/orders/{orderId}";
        var info=RequestMappingInfo.paths(route).methods(RequestMethod.GET).build();
        when(mapping.getHandlerMethods()).thenReturn(Map.of(info,mock(HandlerMethod.class)));
        var resolver=new ApiOperationUrlResolver(urls,provider);
        var tenant=UUID.randomUUID();
        var order=UUID.randomUUID();
        assertEquals("https://test.example.kz:8443/rm/api/v1/tenants/"+tenant+"/sales/orders/"+order,
            resolver.resolve(RequestMethod.GET,route,Map.of("orderId",order,"tenantId",tenant)).toString());
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(RequestMethod.POST,route,Map.of("orderId",order,"tenantId",tenant)));
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(RequestMethod.GET,route,Map.of("tenantId",tenant)));
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(RequestMethod.GET,route,Map.of("orderId",order,"tenantId",tenant,"extra","x")));
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(RequestMethod.GET,route,Map.of("orderId","../bad","tenantId",tenant)));
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(RequestMethod.GET,"/api/v1/unknown",Map.of()));
    }
}

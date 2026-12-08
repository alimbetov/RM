package kz.rm.url;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import kz.rm.autoorder.AuthenticatedBuyerOrders;
import kz.rm.autoorder.CommercialAuthenticatedReadsController;
import kz.rm.bootstrap.HealthController;
import kz.rm.crm.CrmEmailUnsubscribeService;
import kz.rm.crm.CrmPublicUnsubscribeController;
import kz.rm.files.*;
import kz.rm.iam.*;
import kz.rm.sales.*;
import kz.rm.storefront.PublicStorefrontController;
import kz.rm.storefront.PublishedOfferCardQuery;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Actual conditional MVC registration, isolated from database and domain effects.
 * Complements, not replaces, full application security and business HTTP tests. */
class UrlRuntimeProfileMatrixTest {
    @Configuration(proxyBeanMethods=false)
    @EnableWebMvc
    @Import({HealthController.class,IamProfileController.class,CommercialAuthenticatedReadsController.class,
        SalesAuthenticatedCommandController.class,FileBinaryController.class,
        PublicStorefrontController.class,CrmPublicUnsubscribeController.class})
    static class Mvc {}

    private static final Set<String> NATIVE=Set.of(
        "GET /api/v1/iam/me/profile","PUT /api/v1/iam/me/profile",
        "GET /api/v1/iam/me/email-verification","POST /api/v1/iam/me/password/change",
        "POST /api/v1/iam/me/email-change-requests","POST /api/v1/iam/me/email-change-confirmations",
        "DELETE /api/v1/iam/me/email-change-requests");
    private static final Set<String> OIDC=Set.of(
        "GET /api/v1/commercial/buyer/orders",
        "GET /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}",
        "GET /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/events",
        "POST /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/confirm",
        "POST /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/fulfill");
    private static final Set<String> BINARY=Set.of(
        "POST /api/v1/binary/tenants/{tenantId}/files/upload-intents",
        "PUT /api/v1/binary/tenants/{tenantId}/files/upload-intents/{fileId}/content",
        "GET /api/v1/binary/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content",
        "POST /api/v1/binary/tenants/{tenantId}/catalog/items/{itemId}/public-images",
        "DELETE /api/v1/binary/tenants/{tenantId}/catalog/public-images/{publicRef}");
    private static final Set<String> STOREFRONT=Set.of(
        "GET /api/v1/public/storefront/offers/{publicRef}","GET /api/v1/public/storefront/images/{publicRef}");
    private static final Set<String> COMMUNICATIONS=Set.of(
        "GET /api/v1/public/communications/preferences/{token}",
        "POST /api/v1/public/communications/preferences/{token}",
        "POST /api/v1/public/communications/unsubscribe/{token}",
        "POST /api/v1/public/communications/unsubscribe-all/{token}");
    private static final Pattern VARIABLE=Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)\\}");
    private static final String ID="12345678-1234-4321-8123-123456789abc";

    private WebApplicationContextRunner runner() {
        return new WebApplicationContextRunner().withUserConfiguration(Mvc.class)
            .withBean(NativeSessionService.class,()->mock(NativeSessionService.class))
            .withBean(NativeAuthHttpAdmission.class,()->mock(NativeAuthHttpAdmission.class))
            .withBean(EmailIdentityService.class,()->mock(EmailIdentityService.class))
            .withBean(GlobalUserProfileService.class,()->mock(GlobalUserProfileService.class))
            .withBean(OidcActorResolver.class,()->mock(OidcActorResolver.class))
            .withBean(AuthenticatedBuyerOrders.class,()->mock(AuthenticatedBuyerOrders.class))
            .withBean(AuthenticatedSalesQueries.class,()->mock(AuthenticatedSalesQueries.class))
            .withBean(AuthenticatedSalesCommands.class,()->mock(AuthenticatedSalesCommands.class))
            .withBean(FileUploadCompletionService.class,()->mock(FileUploadCompletionService.class))
            .withBean(AuthenticatedFilesBinaryReads.class,()->mock(AuthenticatedFilesBinaryReads.class))
            .withBean(CatalogPublicProductMedia.class,()->mock(CatalogPublicProductMedia.class))
            .withBean(AuthenticatedFilesCommands.class,()->mock(AuthenticatedFilesCommands.class))
            .withBean(PublishedOfferCardQuery.class,()->mock(PublishedOfferCardQuery.class))
            .withBean(CrmEmailUnsubscribeService.class,()->mock(CrmEmailUnsubscribeService.class));
    }

    @Test void featureFlagsControlRegisteredOperationsAndResolverAdmission() {
        // Each namespace enabled alone, invalid binary-only combination, all enabled, default deny.
        for(int flags: new int[]{0,1,2,4,6,8,16,31}){
            boolean nativeEnabled=(flags&1)!=0,oidc=(flags&2)!=0,binary=(flags&4)!=0,
                storefront=(flags&8)!=0,communications=(flags&16)!=0;
            Set<String> expected=new TreeSet<>(Set.of("GET /api/v1/health"));
            if(nativeEnabled)expected.addAll(NATIVE);
            if(oidc)expected.addAll(OIDC);
            if(oidc&&binary)expected.addAll(BINARY);
            if(storefront)expected.addAll(STOREFRONT);
            if(communications)expected.addAll(COMMUNICATIONS);
            runner().withPropertyValues(
                "rm.security.native.qualification-enabled="+nativeEnabled,
                "rm.security.oidc.enabled="+oidc,
                "rm.security.binary.qualification-enabled="+binary,
                "rm.security.public-storefront.qualification-enabled="+storefront,
                "rm.security.public-communications.qualification-enabled="+communications)
                .run(context->{
                    assertNull(context.getStartupFailure(), "MVC matrix startup flags="+flags);
                    var mapping=context.getBean("requestMappingHandlerMapping",RequestMappingHandlerMapping.class);
                    Set<String> actual=new TreeSet<>();
                    mapping.getHandlerMethods().keySet().forEach(info->{
                        for(String path:info.getPatternValues())if(path.startsWith("/api/v1/"))
                            for(var verb:info.getMethodsCondition().getMethods())actual.add(verb.name()+" "+path);
                    });
                    assertEquals(expected,actual,"MVC flag matrix="+flags);
                    var urls=new PublicUrlResolver(new RmUrlProperties("https","matrix.example.test",8443,"/rm"));
                    var resolver=new ApiOperationUrlResolver(urls,context.getBeanProvider(RequestMappingHandlerMapping.class));
                    Set<String> universe=new TreeSet<>(Set.of("GET /api/v1/health"));
                    for(var group:List.of(NATIVE,OIDC,BINARY,STOREFRONT,COMMUNICATIONS))universe.addAll(group);
                    for(String op:universe){
                        var parts=op.split(" ",2);
                        var method=RequestMethod.valueOf(parts[0]);
                        var path=parts[1];
                        var params=variables(path);
                        if(expected.contains(op)){
                            String expanded=path;
                            for(var entry:params.entrySet())expanded=expanded.replace("{"+entry.getKey()+"}",entry.getValue());
                            assertEquals("https://matrix.example.test:8443/rm"+expanded,
                                resolver.resolve(method,path,params).toString(),op);
                        }else assertThrows(IllegalArgumentException.class,()->resolver.resolve(method,path,params),op);
                    }
                });
        }
    }

    private static Map<String,String> variables(String path){
        var values=new LinkedHashMap<String,String>();
        var matcher=VARIABLE.matcher(path);
        while(matcher.find()){
            String name=matcher.group(1);
            values.put(name,name.equals("token")?"A".repeat(43):name.equals("publicRef")?"B".repeat(32):ID);
        }
        return values;
    }
}

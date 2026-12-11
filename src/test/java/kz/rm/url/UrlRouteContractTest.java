package kz.rm.url;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import kz.rm.files.*;
import kz.rm.storefront.PublicStorefrontController;
import kz.rm.sales.BuyerOrderQrController;
import kz.rm.sales.SellerOrderQrController;
import kz.rm.crm.CrmPublicUnsubscribeController;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;
import static org.junit.jupiter.api.Assertions.*;

class UrlRouteContractTest {
    @Test void resolvedRoutesMustMatchControllerMappings() {
        assertRoute(kz.rm.sales.SalesOrderController.class,"GET",ApiRoutes.SALES_ORDERS+ApiRoutes.ORDER_DETAIL);
        assertRoute(kz.rm.tasks.TaskController.class,"GET",ApiRoutes.TASKS+ApiRoutes.TASK_DETAIL);
        assertRoute(kz.rm.evt.NativeNotificationController.class,"GET",ApiRoutes.NOTIFICATIONS+ApiRoutes.NOTIFICATION_DETAIL);
        assertRoute(FileMetadataController.class,"GET",ApiRoutes.FILES+ApiRoutes.UPLOAD_INTENT);
        assertRoute(FileMetadataController.class,"GET",ApiRoutes.FILES+ApiRoutes.AVATAR);
        assertRoute(EnterpriseMediaController.class,"GET",ApiRoutes.FILES+ApiRoutes.MEDIA_REFERENCES);
        assertRoute(FileMetadataController.class,"PUT",ApiRoutes.FILES+ApiRoutes.UPLOAD_CONTENT);
        assertRoute(EnterpriseMediaController.class,"GET",ApiRoutes.FILES+ApiRoutes.ATTACHMENT_CONTENT);
        assertRoute(EnterpriseMediaController.class,"GET",ApiRoutes.FILES+ApiRoutes.MEDIA_CONTENT);
        assertRoute(NativeReportController.class,"GET",ApiRoutes.TENANTS+ApiRoutes.REPORT_CONTENT);
        assertRoute(CatalogGalleryController.class,"GET",ApiRoutes.GALLERY);
        assertRoute(PublicStorefrontController.class,"GET",ApiRoutes.STOREFRONT+ApiRoutes.PUBLIC_IMAGE);
        assertRoute(PublicStorefrontController.class,"GET",ApiRoutes.STOREFRONT+ApiRoutes.PUBLIC_OFFER);
        assertRoute(BuyerOrderQrController.class,"GET",ApiRoutes.BUYER+ApiRoutes.ORDER_BY_QR);
        assertRoute(SellerOrderQrController.class,"GET",ApiRoutes.SALES+ApiRoutes.ORDER_BY_QR);
        assertRoute(CrmPublicUnsubscribeController.class,"POST",ApiRoutes.COMMUNICATIONS+ApiRoutes.UNSUBSCRIBE);
        assertRoute(CrmPublicUnsubscribeController.class,"GET",ApiRoutes.COMMUNICATIONS+ApiRoutes.PREFERENCES);
        assertRoute(CrmPublicUnsubscribeController.class,"POST",ApiRoutes.COMMUNICATIONS+ApiRoutes.PREFERENCES);
        assertRoute(CrmPublicUnsubscribeController.class,"POST",ApiRoutes.COMMUNICATIONS+ApiRoutes.UNSUBSCRIBE_ALL);
    }

    /** Inspect compiled controller declarations regardless of feature-flag conditions.
     * This is a structural check, not a substitute for registered runtime mappings. */
    @Test void allDeclaredApiOperationsUseCanonicalAddressSpace() throws Exception {
        var resources=new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        var readers=new org.springframework.core.type.classreading.CachingMetadataReaderFactory(resources);
        var operations=new java.util.TreeSet<String>();
        var controllers=new java.util.TreeSet<String>();
        var first=new PublicUrlResolver(new RmUrlProperties("https","first.example.test",443,""));
        var second=new PublicUrlResolver(new RmUrlProperties("https","second.example.test",8443,"/rm"));
        var placeholder=java.util.regex.Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)\\}");
        for(var resource:resources.getResources("classpath*:kz/rm/**/*.class")){
            var metadata=readers.getMetadataReader(resource).getAnnotationMetadata();
            if(!metadata.hasAnnotation(RestController.class.getName()))continue;
            var controller=Class.forName(metadata.getClassName(),false,getClass().getClassLoader());
            var base=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(controller,RequestMapping.class);
            String[] prefixes=base==null?new String[]{""}:paths(base.value(),base.path());
            for(var method:controller.getDeclaredMethods()){
                var mapping=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(method,RequestMapping.class);
                if(mapping==null)continue;
                for(String prefix:prefixes)for(String suffix:paths(mapping.value(),mapping.path())){
                    String route=prefix+suffix;
                    if(!route.startsWith("/api/v1/"))continue;
                    controllers.add(controller.getName());
                    assertTrue(mapping.method().length>0,()->"Unbounded HTTP method: "+route);
                    var matcher=placeholder.matcher(route);
                    var values=new java.util.ArrayList<Object>();
                    while(matcher.find())values.add("sample_"+(values.size()+1));
                    String expected=route;
                    for(Object value:values)expected=placeholder.matcher(expected).replaceFirst(value.toString());
                    assertEquals("https://first.example.test"+expected,first.resolve(route,values.toArray()).toString(),route);
                    assertEquals("https://second.example.test:8443/rm"+expected,second.resolve(route,values.toArray()).toString(),route);
                    for(var verb:mapping.method())operations.add(verb.name()+" "+route);
                }
            }
        }
        var expectedOperations=new java.util.TreeSet<String>();
        try(var input=getClass().getResourceAsStream("/contracts/native-v1.routes")){
            assertNotNull(input);
            var frozen=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
            assertEquals(361,frozen.size());
            for(String row:frozen){
                String key=row.substring(0,row.lastIndexOf(' '));
                assertTrue(expectedOperations.add(key),()->"Duplicate Native route: "+key);
                assertTrue(operations.contains(key),()->"Missing declared operation: "+key);
            }
        }
        // Independent non-native contract sentinels, including conditionally enabled routes.
        for(String operation:java.util.List.of(
            "GET /api/v1/health",
            "GET /api/v1/public/storefront/offers/{publicRef}",
            "GET /api/v1/public/storefront/images/{publicRef}",
            "GET /api/v1/public/communications/preferences/{token}",
            "POST /api/v1/public/communications/unsubscribe/{token}",
            "POST /api/v1/public/communications/unsubscribe-all/{token}",
            "GET /api/v1/commercial/buyer/orders",
            "POST /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/confirm",
            "POST /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/fulfill",
            "PUT /api/v1/binary/tenants/{tenantId}/files/upload-intents/{fileId}/content",
            "GET /api/v1/binary/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content"))
            assertTrue(operations.contains(operation),()->"Missing declared transport operation: "+operation);
        try(var input=getClass().getResourceAsStream("/contracts/non-native-v1.routes")){
            assertNotNull(input);
            for(String operation:new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList())
                assertTrue(expectedOperations.add(operation),()->"Duplicate Non-Native route: "+operation);
        }
        // Staged EVT G2 declarations are deliberately outside the admitted Native inventory.
        for(String operation:java.util.List.of(
            "GET /api/v1/tenants/{tenantId}/evt/policies",
            "GET /api/v1/tenants/{tenantId}/evt/policies/catalog",
            "GET /api/v1/tenants/{tenantId}/evt/policies/{ruleId}",
            "POST /api/v1/tenants/{tenantId}/evt/policies",
            "PUT /api/v1/tenants/{tenantId}/evt/policies/{ruleId}",
            "GET /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/history",
            "PUT /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/state",
            "POST /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/preview")){
            assertTrue(expectedOperations.add(operation),()->"Duplicate staged operation: "+operation);
        }
        for(String operation:java.util.List.of(
            "GET /api/v1/tenants/{tenantId}/reports/templates",
            "POST /api/v1/tenants/{tenantId}/reports/jobs",
            "GET /api/v1/tenants/{tenantId}/reports/jobs",
            "GET /api/v1/tenants/{tenantId}/reports/jobs/{instanceId}",
            "POST /api/v1/tenants/{tenantId}/reports/jobs/{instanceId}/retry")){
            assertTrue(expectedOperations.add(operation),()->"Duplicate staged operation: "+operation);
        }
        assertEquals(expectedOperations,operations,"Complete declared API inventory drift");
        System.out.println("RM URL declared controllers="+controllers.size()+", operations="+operations.size());
    }

    @Test void stagedEvtContractMatchesControllerAndRemainsOutsideAdmittedInventory() throws Exception {
        var doc=new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(
            java.nio.file.Path.of("docs/spec/rm-native-evt-management-v1.staged.openapi.json")));
        assertEquals("HOLD",doc.path("x-rm-admission").asText());
        var controller=kz.rm.evt.NativeEventPolicyController.class;
        var declared=new java.util.TreeSet<String>();
        for(var method:controller.getDeclaredMethods()){
            var mapping=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(method,RequestMapping.class);
            if(mapping==null)continue;
            for(var verb:mapping.method())for(String suffix:paths(mapping.value(),mapping.path()))
                declared.add(verb.name()+" "+ApiRoutes.EVT_POLICIES+suffix);
        }
        var documented=new java.util.TreeSet<String>();
        var ids=new HashSet<String>();
        for(var path:doc.path("paths").properties())for(var op:path.getValue().properties()){
            assertEquals("STAGED_NOT_ADMITTED",op.getValue().path("x-rm-contract-status").asText());
            assertTrue(ids.add(op.getValue().path("operationId").asText()));
            documented.add(op.getKey().toUpperCase(java.util.Locale.ROOT)+" "+path.getKey());
        }
        assertEquals(8,documented.size());
        assertEquals(declared,documented);
        try(var input=getClass().getResourceAsStream("/contracts/native-v1.routes")){
            assertNotNull(input);
            var admitted=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            for(String operation:documented)assertFalse(admitted.lines().anyMatch(row->row.startsWith(operation+" ")));
        }
        verifyLocalRefs(doc,doc);
    }

    @Test void stagedReportManagementContractMatchesController() throws Exception {
        var doc=new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(
            java.nio.file.Path.of("docs/spec/rm-native-report-jobs-v1.staged.openapi.json")));
        assertEquals("HOLD",doc.path("x-rm-admission").asText());
        var declared=new java.util.TreeSet<String>();
        for(var method:kz.rm.intelligence.NativeReportJobController.class.getDeclaredMethods()){
            var mapping=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(method,RequestMapping.class);
            if(mapping==null)continue;
            for(var verb:mapping.method())for(String suffix:paths(mapping.value(),mapping.path()))
                declared.add(verb.name()+" "+ApiRoutes.TENANTS+suffix);
        }
        var documented=new java.util.TreeSet<String>();
        var ids=new HashSet<String>();
        for(var path:doc.path("paths").properties())for(var op:path.getValue().properties()){
            assertEquals("STAGED_NOT_ADMITTED",op.getValue().path("x-rm-contract-status").asText());
            assertTrue(ids.add(op.getValue().path("operationId").asText()));
            documented.add(op.getKey().toUpperCase(java.util.Locale.ROOT)+" "+path.getKey());
        }
        assertEquals(5,documented.size());
        assertEquals(declared,documented);
        try(var input=getClass().getResourceAsStream("/contracts/native-v1.routes")){
            assertNotNull(input);
            var admitted=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            for(String operation:documented)assertFalse(admitted.lines().anyMatch(row->row.startsWith(operation+" ")));
        }
        verifyLocalRefs(doc,doc);
    }

    private static void verifyLocalRefs(tools.jackson.databind.JsonNode root,tools.jackson.databind.JsonNode node){
        if(node.isObject()&&node.has("$ref")){
            String ref=node.path("$ref").asText();
            assertTrue(ref.startsWith("#/"),ref);
            assertFalse(root.at(ref.substring(1)).isMissingNode(),ref);
        }
        for(var child:node)verifyLocalRefs(root,child);
    }

    private static void assertRoute(Class<?> controller,String verb,String expected) {
        var base=controller.getAnnotation(RequestMapping.class);
        Set<String> mappings=new HashSet<>();
        for(var method:controller.getDeclaredMethods()) {
            String[] suffix=null;
            if("GET".equals(verb)&&method.isAnnotationPresent(GetMapping.class))
                suffix=paths(method.getAnnotation(GetMapping.class).value(),method.getAnnotation(GetMapping.class).path());
            if("POST".equals(verb)&&method.isAnnotationPresent(PostMapping.class))
                suffix=paths(method.getAnnotation(PostMapping.class).value(),method.getAnnotation(PostMapping.class).path());
            if("PUT".equals(verb)&&method.isAnnotationPresent(PutMapping.class))
                suffix=paths(method.getAnnotation(PutMapping.class).value(),method.getAnnotation(PutMapping.class).path());
            if(suffix!=null)
                for(String prefix:paths(base.value(),base.path()))
                    for(String part:suffix) mappings.add(prefix+part);
        }
        assertTrue(mappings.contains(expected),()->controller.getSimpleName()+" "+verb+" "+expected+" missing: "+mappings);
    }
    private static String[] paths(String[] value,String[] path) {
        String[] selected=value.length>0?value:path;
        return selected.length==0?new String[]{""}:Arrays.copyOf(selected,selected.length);
    }
}

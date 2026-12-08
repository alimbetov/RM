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

package kz.rm.url;

import java.net.URI;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Addresses only: QR references do not bypass existing buyer/seller admission. */
@Component
public class BusinessUrlResolver {
    private final PublicUrlResolver urls;
    public BusinessUrlResolver(PublicUrlResolver urls) { this.urls = urls; }
    public URI offer(String ref) {
        return urls.resolve(ApiRoutes.STOREFRONT + ApiRoutes.PUBLIC_OFFER, reference(ref,32));
    }
    public URI buyerOrder(String ref) {
        return urls.resolve(ApiRoutes.BUYER + ApiRoutes.ORDER_BY_QR, reference(ref,32));
    }
    public URI sellerOrder(UUID tenant, String ref) {
        return urls.resolve(ApiRoutes.SALES + ApiRoutes.ORDER_BY_QR, tenant, reference(ref,32));
    }
    public URI salesOrder(UUID tenant, UUID order) {
        return urls.resolve(ApiRoutes.SALES_ORDERS + ApiRoutes.ORDER_DETAIL,tenant,order);
    }
    public URI task(UUID tenant, UUID task) {
        return urls.resolve(ApiRoutes.TASKS + ApiRoutes.TASK_DETAIL,tenant,task);
    }
    public URI managerTask(UUID tenant, UUID task) {
        return urls.resolve(ApiRoutes.TASK_MANAGER+ApiRoutes.TASK_DETAIL,tenant,task);
    }
    public URI notification(UUID tenant, UUID notification) {
        return urls.resolve(ApiRoutes.NOTIFICATIONS + ApiRoutes.NOTIFICATION_DETAIL,tenant,notification);
    }
    public URI gallery(UUID tenant, UUID item) {
        return urls.resolve(ApiRoutes.GALLERY,tenant,item);
    }
    // Capability URLs must never be logged, stored or returned to unrelated actors.
    public URI unsubscribe(String token) {
        return urls.resolve(ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE,reference(token,43));
    }
    public URI preferences(String token) {
        return urls.resolve(ApiRoutes.COMMUNICATIONS + ApiRoutes.PREFERENCES,reference(token,43));
    }
    public URI unsubscribeAll(String token) {
        return urls.resolve(ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE_ALL,reference(token,43));
    }
    private static String reference(String value,int length) {
        if (value == null || value.length() != length || !value.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("Invalid RM reference");
        return value;
    }
}

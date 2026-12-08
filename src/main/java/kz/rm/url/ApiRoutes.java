package kz.rm.url;

/** Compile-time route constants shared by MVC mappings and URL producers. */
public final class ApiRoutes {
    private ApiRoutes() {}
    public static final String API_V1 = "/api/v1";
    public static final String TENANTS = API_V1 + "/tenants/{tenantId}";
    public static final String FILES = TENANTS + "/files";
    public static final String BINARY_TENANTS = API_V1 + "/binary/tenants/{tenantId}";
    public static final String STOREFRONT = API_V1 + "/public/storefront";
    public static final String GALLERY = TENANTS + "/catalog/items/{itemId}/gallery";
    public static final String UPLOAD_CONTENT = "/upload-intents/{fileId}/content";
    public static final String ATTACHMENT_CONTENT = "/customer-attachments/{attachmentId}/content";
    public static final String MEDIA_CONTENT = "/media/{fileId}/content";
    public static final String REPORT_CONTENT = "/reports/{instanceId}/content";
    public static final String PUBLIC_IMAGE = "/images/{publicRef}";
    public static final String PUBLIC_OFFER = "/offers/{publicRef}";
    public static final String BUYER = API_V1 + "/buyer";
    public static final String SALES = TENANTS + "/sales";
    public static final String ORDER_BY_QR = "/orders/by-qr/{publicRef}";
    public static final String COMMUNICATIONS = API_V1 + "/public/communications";
    public static final String UNSUBSCRIBE = "/unsubscribe/{token}";
    public static final String PREFERENCES = "/preferences/{token}";
    public static final String UNSUBSCRIBE_ALL = "/unsubscribe-all/{token}";
    public static final String HEALTH = API_V1 + "/health";
    public static final String TASKS = TENANTS + "/tasks";
    public static final String TASK_DETAIL = "/{taskId}";
    public static final String SALES_ORDERS = SALES + "/orders";
    public static final String ORDER_DETAIL = "/{orderId}";
    public static final String EVT_POLICIES = TENANTS + "/evt/policies";
    public static final String EVT_CATALOG = "/catalog";
    public static final String EVT_RULE = "/{ruleId}";
    public static final String EVT_HISTORY = EVT_RULE + "/history";
    public static final String EVT_TRANSITION = EVT_RULE + "/state";
    public static final String EVT_PREVIEW = EVT_RULE + "/preview";
    public static final String NOTIFICATIONS = TENANTS + "/notifications";
    public static final String NOTIFICATION_DETAIL = "/{notificationId}";
    public static final String UPLOAD_INTENTS = "/upload-intents";
    public static final String UPLOAD_INTENT = UPLOAD_INTENTS + "/{fileId}";
    public static final String ATTACHMENTS = "/customer-attachments";
    public static final String ATTACHMENT = ATTACHMENTS + "/{attachmentId}";
    public static final String MEDIA = "/media";
    public static final String MEDIA_INTENTS = MEDIA + "/upload-intents";
    public static final String MEDIA_REFERENCES = MEDIA + "/{fileId}/references";
    public static final String MEDIA_DELETE = MEDIA + "/{fileId}/delete";
    public static final String AVATAR = "/avatars/{ownerType}/{ownerId}";
    public static final String CUSTOMER_ATTACHMENTS = "/customers/{customerId}/attachments";
    public static final String GALLERY_IMAGES = "/images";
    public static final String GALLERY_REMOVE = "/images/{imageId}/remove";
    public static final String GALLERY_ORDER = "/order";
    public static final String TASK_MANAGER = TASKS + "/manager";
    public static final String REPORT_TEMPLATES = "/reports/templates";
    public static final String REPORT_JOBS = "/reports/jobs";
    public static final String REPORT_JOB_DETAIL = REPORT_JOBS + "/{instanceId}";
    public static final String REPORT_DETAIL = "/reports/{instanceId}";
    public static final String RADAR_REPORTS = "/radar/reports";
    public static final String BINARY_PUBLISH_IMAGE = "/catalog/items/{itemId}/public-images";
    public static final String BINARY_REVOKE_IMAGE = "/catalog/public-images/{publicRef}";
}

package kz.rm.iam;

import kz.rm.architecture.DomainModule;

/**
 * Explicit internal permissions; an unregistered domain operation is denied.
 * Transport adapters MUST derive actor identity from a verified principal.
 */
public enum DomainPermission {
    TENANT_RBAC_MANAGE(DomainModule.IAM),
    CRM_READ(DomainModule.CRM),
    ORGANIZATION_LOCATION_READ(DomainModule.ORG),
    INVENTORY_STOCK_READ(DomainModule.INVENTORY),
    SALES_ORDER_READ(DomainModule.SALES),
    SALES_ORDER_CREATE(DomainModule.SALES),
    SALES_PROPOSAL_RESPOND(DomainModule.SALES),
    SALES_ORDER_CONFIRM(DomainModule.SALES),
    SALES_ORDER_CANCEL(DomainModule.SALES),
    SALES_ORDER_FULFILL(DomainModule.SALES),
    SALES_RETURN_REVIEW(DomainModule.SALES),
    SALES_RETURN_RECEIVE(DomainModule.SALES),
    SALES_RETURN_INSPECT(DomainModule.SALES),
    SALES_RETURN_POST(DomainModule.SALES),
    SALES_PACKAGING_MANAGE(DomainModule.SALES),
    INVENTORY_RECEIVE(DomainModule.INVENTORY),
    INVENTORY_ADJUST(DomainModule.INVENTORY),
    INVENTORY_RESERVE(DomainModule.INVENTORY),
    INVENTORY_RELEASE(DomainModule.INVENTORY),
    INVENTORY_FULFILL(DomainModule.INVENTORY),
    CRM_PII_READ(DomainModule.CRM),
    CRM_WRITE(DomainModule.CRM),
    ORGANIZATION_LOCATION_WRITE(DomainModule.ORG),
    INVENTORY_SETTINGS_MANAGE(DomainModule.INVENTORY),
    FILES_UPLOAD(DomainModule.FILES),
    FILES_READ(DomainModule.FILES),
    FILES_ATTACH(DomainModule.FILES),
    FILES_DETACH(DomainModule.FILES),
    FILES_DELETE(DomainModule.FILES),
    CATALOG_READ(DomainModule.CATALOG),
    CATALOG_WRITE(DomainModule.CATALOG),
    CATALOG_PRICE_MANAGE(DomainModule.CATALOG),
    CATALOG_PUBLISH(DomainModule.CATALOG),
    STOREFRONT_OFFER_MANAGE(DomainModule.SALES),
    STOREFRONT_OFFER_PUBLISH(DomainModule.SALES),
    TASK_READ(DomainModule.TASKS),
    TASK_MANAGE(DomainModule.TASKS),
    TASK_EXECUTE(DomainModule.TASKS),
    REPORT_READ(DomainModule.INTELLIGENCE),
    REPORT_GENERATE(DomainModule.INTELLIGENCE),
    REPORT_AUDIENCE_MANAGE(DomainModule.INTELLIGENCE),
    REPORT_RETENTION_MANAGE(DomainModule.INTELLIGENCE),
    EVT_PREVIEW(DomainModule.EVT),
    EVT_POLICY_MANAGE(DomainModule.EVT),
    EVT_SIMULATE(DomainModule.EVT),
    EVT_INAPP_QUALIFY(DomainModule.EVT),
    EVT_INBOX_READ(DomainModule.EVT),
    EVT_WORKER_DISCOVER(DomainModule.EVT),
    EVT_OBSERVE(DomainModule.EVT);

    private final DomainModule module;
    DomainPermission(DomainModule module) { this.module = module; }
    public DomainModule module() { return module; }
}

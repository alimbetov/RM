package kz.rm.iam;

import kz.rm.url.ApiRoutes;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Native namespace is closed by default; explicit routes are available only
 * in qualification mode. CSRF stays enabled even when OIDC is configured.
 * No JWT-to-cookie fallback, no servlet HttpSession, no production admission.
 */
@Configuration(proxyBeanMethods=false)
public class RmNativeHttpSecurity {
    @Bean
    CookieCsrfTokenRepository nativeCsrfRepository() {
        var csrf=CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName("__Host-rm-csrf");
        csrf.setHeaderName("X-RM-CSRF");
        csrf.setCookieCustomizer(c->c.secure(true).path("/").sameSite("Strict"));
        return csrf;
    }

    @Bean
    @Order(10)
    SecurityFilterChain rmNativeReservedChain(HttpSecurity http,NativeSessionService sessions,
            CookieCsrfTokenRepository csrf,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.qualification-enabled:false}") boolean qualification,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.management-http-qualification-enabled:false}") boolean managementHttp,
            @org.springframework.beans.factory.annotation.Value("${rm.reporting.management.qualification-enabled:false}") boolean reportManagement,
            @org.springframework.beans.factory.annotation.Value("${rm.evt.management.qualification-enabled:false}") boolean evtManagement,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.origin:}") String origin, kz.rm.url.PublicUrlResolver urls) throws Exception {
        http.securityMatcher("/api/v1/iam/**","/api/v1/tenants/*/iam/**","/api/v1/tenants/*/organization/**","/api/v1/tenants/*/crm/**","/api/v1/reference/kato/**","/api/v1/tenants/*/catalog/**","/api/v1/tenants/*/storefront/**","/api/v1/tenants/*/files/**","/api/v1/tenants/*/sales/**","/api/v1/tenants/*/inventory/**","/api/v1/tenants/*/fx/**","/api/v1/buyer/**","/api/v1/reference/fx/**","/api/v1/tenants/*/tasks/**","/api/v1/tenants/*/employees/**","/api/v1/tenants/*/intelligence/**","/api/v1/tenants/*/reports/**","/api/v1/tenants/*/radar/**","/api/v1/tenants/*/notifications/**","/api/v1/tenants/*/evt/**")
            .csrf(c->c.csrfTokenRepository(csrf)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .requestCache(c->c.disable())
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a->{
                // Candidate-only exact allowlist, not part of the active contract.
                NativeManagementQualificationAdmission.admit(a,qualification&&managementHttp&&reportManagement,
                    qualification&&managementHttp&&evtManagement);
                // Staged report management must not fall through to the existing
                // GET /reports/{instanceId} matcher. Reserve the namespace first.
                a.requestMatchers(ApiRoutes.TENANTS+ApiRoutes.REPORT_TEMPLATES,
                    ApiRoutes.TENANTS+ApiRoutes.REPORT_JOBS,
                    ApiRoutes.TENANTS+ApiRoutes.REPORT_JOBS+"/**").denyAll();
                if(qualification) {
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        ApiRoutes.NOTIFICATIONS,
                        "/api/v1/tenants/{tenantId}/notifications/unread-count",
                        ApiRoutes.NOTIFICATIONS + ApiRoutes.NOTIFICATION_DETAIL,
                        "/api/v1/tenants/{tenantId}/reports",
                        ApiRoutes.TENANTS+ApiRoutes.REPORT_DETAIL,
                        ApiRoutes.TENANTS + ApiRoutes.REPORT_CONTENT,
                        ApiRoutes.TENANTS+ApiRoutes.RADAR_REPORTS).authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/overview",
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/contracts",
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/tasks",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/movement-summary",
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/activity",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/historical-summary",
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/order-summary",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/reservation-summary",
                        "/api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/orders",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/abc-xyz",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/overview",
                        "/api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/notifications/{notificationId}/read",
                        "/api/v1/tenants/{tenantId}/intelligence/metrics/query",
                        "/api/v1/tenants/{tenantId}/intelligence/metrics/window",
                        "/api/v1/tenants/{tenantId}/intelligence/metrics/dashboard",
                        "/api/v1/tenants/{tenantId}/intelligence/conclusions/pattern",
                        "/api/v1/tenants/{tenantId}/intelligence/conclusions/factors").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link",
                        "/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link/history",
                        "/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-orders",
                        "/api/v1/buyer/crm-links",
                        "/api/v1/tenants/{tenantId}/tasks/manager",
                        "/api/v1/tenants/{tenantId}/tasks/manager/calendar",
                        "/api/v1/tenants/{tenantId}/tasks/manager/overdue",
                        "/api/v1/tenants/{tenantId}/employees/{userId}/manager",
                        ApiRoutes.TASK_MANAGER+ApiRoutes.TASK_DETAIL,
                        "/api/v1/tenants/{tenantId}/tasks/manager/{taskId}/history",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/responsibility").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link",
                        "/api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/release",
                        "/api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/adjudicate",
                        "/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/confirm",
                        "/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/dispute",
                        "/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/revoke").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/tasks",
                        ApiRoutes.TASKS + ApiRoutes.TASK_DETAIL,
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/history",
                        "/api/v1/tenants/{tenantId}/tasks/manager/queue",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/pending-reconciliation",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/crm-link",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/timing",
                        "/api/v1/tenants/{tenantId}/tasks/overdue",
                        "/api/v1/tenants/{tenantId}/tasks/calendar").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/tasks",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/start",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/block",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/resume",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/complete",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/cancel",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/archive",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.DELETE,
                        "/api/v1/tenants/{tenantId}/employees/{userId}/manager").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/employees/{userId}/manager",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/assignee",
                        "/api/v1/tenants/{tenantId}/tasks/{taskId}/due-at").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/buyer/returns",
                        "/api/v1/buyer/tenants/{tenantId}/returns/{returnId}",
                        "/api/v1/tenants/{tenantId}/sales/returns",
                        "/api/v1/tenants/{tenantId}/sales/returns/{returnId}",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/queue").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/buyer/orders/by-qr/{publicRef}/returns",
                        "/api/v1/buyer/tenants/{tenantId}/returns/{returnId}/reception-proof",
                        "/api/v1/tenants/{tenantId}/sales/returns/{returnId}/review",
                        "/api/v1/tenants/{tenantId}/sales/returns/{returnId}/approve",
                        "/api/v1/tenants/{tenantId}/sales/returns/{returnId}/reject",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/receive",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/inspect",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/post",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/quarantine/resolve").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr",
                        ApiRoutes.BUYER + ApiRoutes.ORDER_BY_QR,
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/qr",
                        ApiRoutes.SALES + ApiRoutes.ORDER_BY_QR,
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/current").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr/rotate",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/start",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/lines/{lineId}/confirm",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/ready",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/resolve-physical",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/repack/{lineId}",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/restart",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/decline-buyer-change",
                        "/api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof",
                        "/api/v1/buyer/orders/by-qr/{publicRef}/request-change",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/no-show",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/buyer-change",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/lines/{lineId}/reverse",
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/complete").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/assignee").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/sales/packaging-catalog",
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging",
                        "/api/v1/buyer/orders/{publicRef}/packaging",
                        "/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}",
                        "/api/v1/reference/fx/nbrk/{currency}",
                        "/api/v1/reference/fx/nbrk/{currency}/revisions",
                        "/api/v1/tenants/{tenantId}/fx/auto/policy-revisions",
                        "/api/v1/tenants/{tenantId}/fx/auto/activations",
                        "/api/v1/tenants/{tenantId}/fx/offers/{offerId}/configuration",
                        "/api/v1/tenants/{tenantId}/fx/offers/{offerId}/calculations",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/positions/{locationId}/{itemId}",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/positions",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/findings").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}/deactivate",
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging",
                        "/api/v1/buyer/orders/{publicRef}/packaging/{serviceLineId}/decision",
                        "/api/v1/tenants/{tenantId}/fx/auto/policy-revisions",
                        "/api/v1/tenants/{tenantId}/fx/auto/approvals",
                        "/api/v1/tenants/{tenantId}/fx/auto/revocations",
                        "/api/v1/tenants/{tenantId}/fx/auto/simulations",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/advance",
                        "/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/fail").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/sales/orders",
                        ApiRoutes.SALES_ORDERS + ApiRoutes.ORDER_DETAIL,
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/events",
                        "/api/v1/tenants/{tenantId}/sales/price-proposals",
                        "/api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}",
                        "/api/v1/tenants/{tenantId}/inventory/positions",
                        "/api/v1/tenants/{tenantId}/inventory/positions/{locationId}/{itemId}",
                        "/api/v1/tenants/{tenantId}/inventory/movements",
                        "/api/v1/tenants/{tenantId}/inventory/receipts",
                        "/api/v1/tenants/{tenantId}/inventory/receipts/{receiptId}",
                        "/api/v1/tenants/{tenantId}/inventory/transfers",
                        "/api/v1/tenants/{tenantId}/inventory/transfers/{transferId}",
                        "/api/v1/tenants/{tenantId}/inventory/reservations",
                        "/api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}",
                        "/api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}/events",
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes",
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}",
                        "/api/v1/tenants/{tenantId}/inventory/settings",
                        "/api/v1/buyer/orders",
                        "/api/v1/buyer/price-proposals",
                        "/api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/sales/orders",
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/confirm",
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/cancel",
                        "/api/v1/tenants/{tenantId}/sales/orders/{orderId}/fulfill",
                        "/api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}/respond",
                        "/api/v1/tenants/{tenantId}/inventory/receipts",
                        "/api/v1/tenants/{tenantId}/inventory/corrections",
                        "/api/v1/tenants/{tenantId}/inventory/write-offs",
                        "/api/v1/tenants/{tenantId}/inventory/transfers",
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes",
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/post",
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/cancel",
                        "/api/v1/tenants/{tenantId}/inventory/settings/initialize",
                        "/api/v1/tenants/{tenantId}/fx/calculations",
                        "/api/v1/tenants/{tenantId}/fx/calculations/{calculationId}/decision",
                        "/api/v1/buyer/checkout/qr",
                        "/api/v1/buyer/tenants/{tenantId}/quotes/{quoteId}/checkout",
                        "/api/v1/buyer/price-proposals",
                        "/api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}/respond").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/lines/{itemId}",
                        "/api/v1/tenants/{tenantId}/inventory/settings/cost-policy",
                        "/api/v1/tenants/{tenantId}/fx/offers/{offerId}/policy",
                        "/api/v1/tenants/{tenantId}/fx/offers/{offerId}/guardrails").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/catalog/groups",
                        "/api/v1/tenants/{tenantId}/catalog/groups/{groupId}",
                        "/api/v1/tenants/{tenantId}/catalog/groups/items/{itemId}/assignment",
                        "/api/v1/tenants/{tenantId}/catalog/items",
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}",
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices",
                        ApiRoutes.GALLERY,
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/history",
                        "/api/v1/tenants/{tenantId}/storefront",
                        "/api/v1/tenants/{tenantId}/storefront/offers",
                        "/api/v1/tenants/{tenantId}/storefront/{storefrontId}",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price-history",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/status",
                        ApiRoutes.FILES + ApiRoutes.AVATAR,
                        ApiRoutes.FILES + ApiRoutes.MEDIA,
                        ApiRoutes.FILES + ApiRoutes.MEDIA_CONTENT,
                        ApiRoutes.FILES + ApiRoutes.MEDIA_REFERENCES,
                        ApiRoutes.FILES + ApiRoutes.ATTACHMENT_CONTENT,
                        ApiRoutes.FILES + ApiRoutes.UPLOAD_INTENT,
                        ApiRoutes.FILES + ApiRoutes.CUSTOMER_ATTACHMENTS).authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/catalog/items",
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices",
                        ApiRoutes.GALLERY + ApiRoutes.GALLERY_IMAGES,
                        ApiRoutes.GALLERY + ApiRoutes.GALLERY_REMOVE,
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/publish",
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/archive",
                        "/api/v1/tenants/{tenantId}/catalog/groups",
                        "/api/v1/tenants/{tenantId}/storefront",
                        "/api/v1/tenants/{tenantId}/storefront/{storefrontId}/publish",
                        "/api/v1/tenants/{tenantId}/storefront/{storefrontId}/pause",
                        "/api/v1/tenants/{tenantId}/storefront/offers",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/approve-kzt",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/publish",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/pause",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/hide",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/revoke",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/reissue",
                        ApiRoutes.FILES + ApiRoutes.MEDIA_INTENTS,
                        ApiRoutes.FILES + ApiRoutes.MEDIA_DELETE,
                        ApiRoutes.FILES + ApiRoutes.UPLOAD_INTENTS,
                        ApiRoutes.FILES + ApiRoutes.ATTACHMENTS).authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        ApiRoutes.FILES + ApiRoutes.AVATAR,
                        ApiRoutes.FILES + ApiRoutes.UPLOAD_CONTENT,
                        ApiRoutes.GALLERY + ApiRoutes.GALLERY_ORDER,
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/model",
                        "/api/v1/tenants/{tenantId}/catalog/items/{itemId}/translation",
                        "/api/v1/tenants/{tenantId}/catalog/groups/items/{itemId}/assignment",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price",
                        "/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.DELETE,
                        ApiRoutes.FILES + ApiRoutes.ATTACHMENT).authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/reference/kato/regions",
                        "/api/v1/reference/kato/territories",
                        "/api/v1/reference/kato/territories/{code}",
                        "/api/v1/reference/kato/territories/{code}/ancestors").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/crm/customers",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/status",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/history",
                        "/api/v1/tenants/{tenantId}/crm/contacts",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/status",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/history",
                        "/api/v1/tenants/{tenantId}/crm/categories",
                        "/api/v1/tenants/{tenantId}/crm/categories/{id}",
                        "/api/v1/tenants/{tenantId}/crm/contracts",
                        "/api/v1/tenants/{tenantId}/crm/contracts/{id}",
                        "/api/v1/tenants/{tenantId}/crm/contracts/{id}/history",
                        "/api/v1/tenants/{tenantId}/crm/interactions",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}/history").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/crm/customers/persons",
                        "/api/v1/tenants/{tenantId}/crm/customers/companies",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/archive",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/restore",
                        "/api/v1/tenants/{tenantId}/crm/contacts",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/archive",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/restore",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents",
                        "/api/v1/tenants/{tenantId}/crm/categories",
                        "/api/v1/tenants/{tenantId}/crm/categories/{id}/archive",
                        "/api/v1/tenants/{tenantId}/crm/contracts",
                        "/api/v1/tenants/{tenantId}/crm/contracts/{id}/renew",
                        "/api/v1/tenants/{tenantId}/crm/interactions",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}/complete",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}/cancel").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/person",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/company",
                        "/api/v1/tenants/{tenantId}/crm/customers/{id}/primary-category",
                        "/api/v1/tenants/{tenantId}/crm/contacts/{id}",
                        "/api/v1/tenants/{tenantId}/crm/categories/{id}",
                        "/api/v1/tenants/{tenantId}/crm/contracts/{id}/dates",
                        "/api/v1/tenants/{tenantId}/crm/contracts/{id}/status",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}/responsible",
                        "/api/v1/tenants/{tenantId}/crm/interactions/{id}/next-action").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy","/api/v1/tenants/{tenantId}/organization/currency-policy/allowed").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy/initialize").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy/allowed/{currency}/{purpose}","/api/v1/tenants/{tenantId}/organization/currency-policy/pricing-anchors/{currency}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/organization/locations","/api/v1/tenants/{tenantId}/organization/locations/{locationId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/organization/locations","/api/v1/tenants/{tenantId}/organization/locations/{locationId}/deactivate",
                        "/api/v1/tenants/{tenantId}/organization/locations/{locationId}/reactivate","/api/v1/tenants/{tenantId}/organization/locations/{locationId}/close").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/organization/locations/{locationId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/iam/auth/csrf").permitAll();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/iam/me/sessions",
                        "/api/v1/iam/me/profile",
                        "/api/v1/iam/me/email-verification",
                        "/api/v1/iam/me/tenants",
                        "/api/v1/iam/me/global-roles",
                        "/api/v1/iam/me/invitations",
                        "/api/v1/iam/me/invitations/versioned",
                        "/api/v1/tenants/{tenantId}/iam/me/access",
                        "/api/v1/tenants/{tenantId}/iam/me/roles",
                        "/api/v1/tenants/{tenantId}/iam/members",
                        "/api/v1/tenants/{tenantId}/iam/members/search",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/personnel",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/warehouse-scopes",
                        "/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/current",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",
                        "/api/v1/tenants/{tenantId}/iam/audit-events",
                        "/api/v1/tenants/{tenantId}/iam/management-audit",
                        "/api/v1/tenants/{tenantId}/iam/responsibility/tasks",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/effective-access",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/offboarding",
                        "/api/v1/tenants/{tenantId}/iam/roles/page",
                        "/api/v1/tenants/{tenantId}/iam/roles/assignments/page",
                        "/api/v1/tenants/{tenantId}/iam/roles",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions",
                        "/api/v1/tenants/{tenantId}/iam/roles/assignments").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/iam/auth/registrations",
                        "/api/v1/iam/auth/registrations/verify",
                        "/api/v1/iam/auth/login",
                        "/api/v1/iam/auth/password-reset-requests",
                        "/api/v1/iam/auth/password-reset-confirmations",
                        "/api/v1/iam/auth/logout").permitAll();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/iam/me/password/change",
                        "/api/v1/iam/me/email-change-requests",
                        "/api/v1/iam/me/email-change-confirmations",
                        "/api/v1/iam/me/tenants/{tenantId}/select",
                        "/api/v1/iam/me/tenants",
                        "/api/v1/tenants/{tenantId}/iam/members/search",
                        "/api/v1/tenants/{tenantId}/iam/readiness/prepare",
                        "/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/stop",
                        "/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/requeue",
                        "/api/v1/iam/me/invitation-code",
                        "/api/v1/tenants/{tenantId}/iam/invitations/redeem-code",
                        "/api/v1/tenants/{tenantId}/iam/invitations",
                        "/api/v1/tenants/{tenantId}/iam/invitations/accept",
                        "/api/v1/tenants/{tenantId}/iam/invitations/versioned",
                        "/api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/accept",
                        "/api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/cancel",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/offboard",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/rehire",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/suspend",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/restore",
                        "/api/v1/tenants/{tenantId}/iam/suspend",
                        "/api/v1/tenants/{tenantId}/iam/restore",
                        "/api/v1/tenants/{tenantId}/iam/roles",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}/accept").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.DELETE,
                        "/api/v1/iam/me/sessions/{sessionId}",
                        "/api/v1/iam/me/sessions",
                        "/api/v1/iam/me/email-change-requests",
                        "/api/v1/iam/me/invitation-code",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",
                        "/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/iam/me/profile",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/personnel",
                        "/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/assignee",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/active",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
                        "/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}").authenticated();
                }
                a.anyRequest().denyAll();
            })
            .exceptionHandling(e->e
                .authenticationEntryPoint((request,response,ex)->RmSecurityProblems.write(response,401,"INVALID_SESSION"))
                .accessDeniedHandler((request,response,ex)->RmSecurityProblems.write(response,403,"ACCESS_DENIED")));
        if(qualification)http.addFilterBefore(new NativeCookieAuthenticationFilter(sessions,new NativeOriginPolicy(kz.rm.url.UrlDeploymentGuard.canonicalNativeOrigin(urls,origin))),
                org.springframework.security.web.csrf.CsrfFilter.class);
        return http.build();
    }
}

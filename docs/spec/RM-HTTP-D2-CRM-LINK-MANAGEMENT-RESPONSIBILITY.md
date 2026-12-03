# RM-HTTP-D.2 — CRM linkage, task management and picking responsibility

IMPLEMENTED / NOT QUALIFIED. Native session qualification only. Existing 40 CRM mappings checked by source inventory (customers 11, contacts 9, contracts 7, interactions 8, categories 5). Buyer discovery exposes only own link IDs, tenant, state and version. Seller order history requires preobserved buyer ID and account fence before workspace admission, then confirms mapping in authoritative SQL. Dispute adjudication revokes, never restores consent. Manager list/detail/history require existing TASK_MANAGE and TASK_READ, same tenant; due range is half-open. This is a tenant-wide operational list, not an employee hierarchy or timing-engine calendar. Picking responsibility list is warehouse-scoped and uses IAM probe terminal predicate. Existing assignPicker command remains limited to CONFIRMED/PREPARING; terminal/reverse recovery remains governed by existing handover commands. No privilege widening for readiness or offboarding.

- GET /api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link
- GET /api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link/history
- GET /api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-orders
- GET /api/v1/buyer/crm-links
- GET /api/v1/tenants/{tenantId}/tasks/manager
- GET /api/v1/tenants/{tenantId}/tasks/manager/{taskId}
- GET /api/v1/tenants/{tenantId}/tasks/manager/{taskId}/history
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/responsibility
- POST /api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link
- POST /api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/release
- POST /api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/adjudicate
- POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/confirm
- POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/dispute
- POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/revoke

Remaining: manager calendar using canonical timing engine and explicit approved hierarchy/scope, buyer tenant display/discovery UX, link history pagination, complete recovery for READY/REVERSE states where reassignment is forbidden, typed link conflicts, verify lock ordering for legacy internal callers, CRM full service-to-method audit and CI. No tests or production activation.

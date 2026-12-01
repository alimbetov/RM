# RM-HTTP-D.1 — Tasks and CRM follow-up

IMPLEMENTED / NOT QUALIFIED. Existing qualification-only Native Session, CSRF, tenant and permission gates remain. Account participants prelocked for task creation and assignment. No direct controller persistence. Calendar and overdue retain existing actor-visible scope (created/assigned), not tenant-wide manager analytics. Cursor coordinates rebuilt with authenticated actor; clients must retain applied filters and limit. Existing IAM offboarding, warehouse assignments, organization locations/currency and responsibility recovery routes retained.

- GET /api/v1/tenants/{tenantId}/tasks
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/history
- GET /api/v1/tenants/{tenantId}/tasks/manager/queue
- GET /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/pending-reconciliation
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/crm-link
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/timing
- GET /api/v1/tenants/{tenantId}/tasks/overdue
- GET /api/v1/tenants/{tenantId}/tasks/calendar
- POST /api/v1/tenants/{tenantId}/tasks
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/start
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/block
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/resume
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/complete
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/cancel
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/archive
- POST /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks
- POST /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled
- PUT /api/v1/tenants/{tenantId}/tasks/{taskId}/assignee
- PUT /api/v1/tenants/{tenantId}/tasks/{taskId}/due-at

Remaining: manager-wide task detail/list/calendar if approved by normative access contract; CRM buyer link discovery and lock-order qualification; CRM service-to-route inventory; picking responsibility recovery; compile/tests and bearer parity. Existing title vocabulary retained. No production enablement.

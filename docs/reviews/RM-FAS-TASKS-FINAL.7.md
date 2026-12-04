# RM-FAS-TASKS-FINAL.7 — REST contract inventory and qualification candidate

Review parent: e57e24005676e18f18172ff61c5b193f76855653. No production routes or DTO changes. Static source/allowlist comparison: 29 operations across five controllers, all SESSION; 16 previous manual definitions, 13 added; intelligence customer tasks endpoint owned separately. Full reviewed Tasks fragment now matches the frozen route set. Existing aggregate exporter verifies handler/allowlist equality and response exposure; added Tasks-specific mandatory manual coverage, path/query binding, request shape/required fields, explicit success and Problem Details checks. Runtime test extends application mapper record-field allowlist and maps 16 source-declared TaskConflictException codes to 409 using actual handler selection; unknown IllegalStateException remains 500. No change to global error classifier. Reviewed documentation is not runtime admission.

Inventory:
- GET /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/pending-reconciliation
- GET /api/v1/tenants/{tenantId}/iam/responsibility/tasks
- GET /api/v1/tenants/{tenantId}/tasks
- GET /api/v1/tenants/{tenantId}/tasks/calendar
- GET /api/v1/tenants/{tenantId}/tasks/manager
- GET /api/v1/tenants/{tenantId}/tasks/manager/calendar
- GET /api/v1/tenants/{tenantId}/tasks/manager/overdue
- GET /api/v1/tenants/{tenantId}/tasks/manager/queue
- GET /api/v1/tenants/{tenantId}/tasks/manager/{taskId}
- GET /api/v1/tenants/{tenantId}/tasks/manager/{taskId}/history
- GET /api/v1/tenants/{tenantId}/tasks/overdue
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/crm-link
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/history
- GET /api/v1/tenants/{tenantId}/tasks/{taskId}/timing
- POST /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks
- POST /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled
- POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/requeue
- POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/stop
- POST /api/v1/tenants/{tenantId}/tasks
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/archive
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/block
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/cancel
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/complete
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/resume
- POST /api/v1/tenants/{tenantId}/tasks/{taskId}/start
- PUT /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/assignee
- PUT /api/v1/tenants/{tenantId}/tasks/{taskId}/assignee
- PUT /api/v1/tenants/{tenantId}/tasks/{taskId}/due-at

Remaining: exact-SHA export and CI, full success response schema parity (existing schema refs and nullable response shapes require runtime reconciliation), actual per-operation negative matrix and proof artifact acceptance. No shared register changes or AUDITED promotion. MVP unchanged.

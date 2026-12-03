# RM-HTTP-B.2 — FX governance, packaging, reconciliation

IMPLEMENTED / NOT QUALIFIED. Native qualification flag remains disabled by default. Existing service contracts and permissions retained.

- GET /api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}
- GET /api/v1/reference/fx/nbrk/{currency}
- GET /api/v1/reference/fx/nbrk/{currency}/revisions
- GET /api/v1/tenants/{tenantId}/inventory/reconciliation/positions/{locationId}/{itemId}
- GET /api/v1/tenants/{tenantId}/inventory/reconciliation/positions
- GET /api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}
- GET /api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/findings
- POST /api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}/deactivate
- POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging
- POST /api/v1/buyer/orders/{publicRef}/packaging/{serviceLineId}/decision
- POST /api/v1/tenants/{tenantId}/fx/auto/policy-revisions
- POST /api/v1/tenants/{tenantId}/fx/auto/approvals
- POST /api/v1/tenants/{tenantId}/fx/auto/revocations
- POST /api/v1/tenants/{tenantId}/fx/auto/simulations
- POST /api/v1/tenants/{tenantId}/inventory/reconciliation/runs
- POST /api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/advance
- POST /api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/fail
- PUT /api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}

FX AUTO authoring is inert; approval/revoke/simulation do not expose live execution. Request DTO target batches capped at 100 and existing 64 KiB strict JSON limit. NBRK reference reads only official non-synthetic persisted evidence for exact dates. No provider import endpoint. Reconciliation is owner-only through TENANT_RBAC_MANAGE plus existing stock-read grant, with explicit REPEATABLE_READ for scan/inspect/advance; no repair command. Packaging uses existing buyer ownership and seller permission checks. Compilation and tests deferred; production HOLD.

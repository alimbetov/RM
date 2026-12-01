# RM-HTTP-R1.2A — CRM native controller adapters

Baseline 3e42df55187b6e55a4b720d472388d25bcb2496c: Development Admission and Exact-SHA PASS; 39 successful, 1 skipped. Qualification-only, production HOLD. IAM and Organization business behavior unchanged.

41 method-specific routes under /api/v1/tenants/{tenantId}/crm. Existing verified service methods only; no raw actor identity; native session admission and CSRF/origin rules. Explicit expectedVersion for existing CAS operations, no fabricated CAS for assignPrimary; idempotent consent and interaction requests use existing request keys. PII write responses remain redacted by service; no new plaintext logs. Interaction responsible account supplied as lock hint, not authority. History read-only via existing service; no separate generic audit API. No new persistence.

| Method | Path |
|---|---|
| GET | /api/v1/tenants/{tenantId}/crm/customers |
| GET | /api/v1/tenants/{tenantId}/crm/customers/{id} |
| GET | /api/v1/tenants/{tenantId}/crm/customers/{id}/status |
| POST | /api/v1/tenants/{tenantId}/crm/customers/persons |
| POST | /api/v1/tenants/{tenantId}/crm/customers/companies |
| PUT | /api/v1/tenants/{tenantId}/crm/customers/{id}/person |
| PUT | /api/v1/tenants/{tenantId}/crm/customers/{id}/company |
| POST | /api/v1/tenants/{tenantId}/crm/customers/{id}/archive |
| POST | /api/v1/tenants/{tenantId}/crm/customers/{id}/restore |
| PUT | /api/v1/tenants/{tenantId}/crm/customers/{id}/primary-category |
| GET | /api/v1/tenants/{tenantId}/crm/customers/{id}/history |
| GET | /api/v1/tenants/{tenantId}/crm/contacts |
| GET | /api/v1/tenants/{tenantId}/crm/contacts/{id} |
| GET | /api/v1/tenants/{tenantId}/crm/contacts/{id}/status |
| POST | /api/v1/tenants/{tenantId}/crm/contacts |
| PUT | /api/v1/tenants/{tenantId}/crm/contacts/{id} |
| POST | /api/v1/tenants/{tenantId}/crm/contacts/{id}/archive |
| POST | /api/v1/tenants/{tenantId}/crm/contacts/{id}/restore |
| POST | /api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents |
| GET | /api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents |
| GET | /api/v1/tenants/{tenantId}/crm/contacts/{id}/history |
| GET | /api/v1/tenants/{tenantId}/crm/categories |
| GET | /api/v1/tenants/{tenantId}/crm/categories/{id} |
| POST | /api/v1/tenants/{tenantId}/crm/categories |
| PUT | /api/v1/tenants/{tenantId}/crm/categories/{id} |
| POST | /api/v1/tenants/{tenantId}/crm/categories/{id}/archive |
| GET | /api/v1/tenants/{tenantId}/crm/contracts |
| GET | /api/v1/tenants/{tenantId}/crm/contracts/{id} |
| POST | /api/v1/tenants/{tenantId}/crm/contracts |
| PUT | /api/v1/tenants/{tenantId}/crm/contracts/{id}/dates |
| PUT | /api/v1/tenants/{tenantId}/crm/contracts/{id}/status |
| POST | /api/v1/tenants/{tenantId}/crm/contracts/{id}/renew |
| GET | /api/v1/tenants/{tenantId}/crm/contracts/{id}/history |
| GET | /api/v1/tenants/{tenantId}/crm/interactions |
| GET | /api/v1/tenants/{tenantId}/crm/interactions/{id} |
| POST | /api/v1/tenants/{tenantId}/crm/interactions |
| PUT | /api/v1/tenants/{tenantId}/crm/interactions/{id}/responsible |
| PUT | /api/v1/tenants/{tenantId}/crm/interactions/{id}/next-action |
| POST | /api/v1/tenants/{tenantId}/crm/interactions/{id}/complete |
| POST | /api/v1/tenants/{tenantId}/crm/interactions/{id}/cancel |
| GET | /api/v1/tenants/{tenantId}/crm/interactions/{id}/history |

New negative MVC coverage for anonymous, bearer, missing CSRF. Positive authenticated CRM lifecycle, PII distinction, two actual tenants, revocation, typed conflicts and exact-SHA evidence remain next qualification. Existing global error mapping retained (unknown IllegalStateException -> 500); no claim of final HTTP contract. Existing buyer linking, key provisioning, cancellation integration ports are not exposed here. Runtime NOT_RUN.

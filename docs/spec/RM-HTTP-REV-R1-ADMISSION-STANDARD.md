# RM-HTTP-REV-R1 — HTTP implementation and review standard

Baseline 19a9a50ea1ae79f894327fdbd61e1b187e3e9bb9; previous CRM CI still executing at start of review. Corrective changes only, no new business capability. New SHA runtime NOT_RUN.

## Mandatory before freezing any domain HTTP API
1. Inventory verified service operations and document intentional omissions. Never expose internal keys, entities, raw actor UUID or unverified ports.
2. Native cookie, origin, CSRF, explicit method/path allowlist, default deny; verified service authorization in transaction. Account hints are not authority; qualify cross-tenant lock effects and order.
3. Dedicated input DTO; required boxed CAS version, explicit null/clear semantics, bounded page/size; no inferred dates. PII redacted in command output and diagnostics.
4. Typed expected failures (400 validation, 401 session, 403 authorization, 404 tenant-local absence, 409 conflict). No message matching or blanket mapping of unknown runtime failures. Preserve safe generic 500; map optimistic lock conflicts narrowly.
5. Stable DTO response shape, pagination, timestamps, idempotency semantics and contract inventory; freeze only after schema/OpenAPI review.
6. Real MVC lifecycle, valid/invalid payload, missing CAS, stale CAS, two existing tenants, permission revocation within same session, separate read/write/PII grants, no denied side effects, idempotent replay, error body safety.
7. H2 and real PostgreSQL, targeted test evidence (no required skips), full exact-SHA admission. Do not infer test execution from commit creation. No next domain until GREEN and remaining required domain tests pass.

## Mandatory URL compliance (RM-URL-STANDARD-R1, 2026-12-08)

Apply [RM-URL-STANDARD-R1](RM-PUBLIC-URL-DEPLOYMENT.md) to every added/changed HTTP operation, generated public link and associated HTTP test. Reconcile method/path with security, route inventory and OpenAPI; use canonical configuration/resolvers for absolute RM addresses and allowed test Origin. Check alternate hostname, encoding, target re-admission and absence of internal storage leakage where applicable. Record evidence and open findings. This adds requirements without reducing any prior HTTP or release gate.

## Review disposition
REV-01/02: typed CRM 409/404 and ORG location 404 added; mixed state/version/missing CAS failures retain generic conflict rather than invent missing distinctions. Unknown failures remain 500. REV-03: HTTP category assignment now requires expectedVersion; legacy internal overload retained. Tests added for typed CRM errors; positive CAS MVC remains pending.
REV-04: TenantKeyService.provision explicitly uses REQUIRES_NEW. Do not call it blindly within onboarding; design atomic provisioning/recoverable post-commit admission first. REV-05/06/07/08/09/10 remain open: positive PII and two-tenant HTTP, account lock abuse/races, currency lock upgrade, load, OpenAPI. No production admission; Catalog HOLD.

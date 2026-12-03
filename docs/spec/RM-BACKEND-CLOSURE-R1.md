# RM-BACKEND-CLOSURE-R1 — return to functional closure

Owner direction 2026-12-03: stop expansion of PERF (R7, Caffeine, partition DDL, Redis, RabbitMQ, metrics expansion). Preserve existing optimizations; repair regressions only. Base 0092eca50cc677134c48c193abf1c6ffe9474633. Module JUnit 47157134190 module-h2 failed testCompile: cache test tx declared inside inner scope. Minimal scope correction, no gate weakening. New SHA pending.

Route baseline: [matrix](../reviews/RM-BACKEND-CLOSURE-R1-ROUTE-BASELINE.md). 311 frozen native routes, 49 reviewed document operations, 262 structural drafts. Runtime MVC exporter adds per-operation controller, handler, request DTO, declared return type, transport admission, OpenAPI operation and explicit open business evidence fields. Do not infer service or permission from URL. Public and OIDC contracts separate. No claim of complete semantic reconciliation.

Execution order: P0 restore compilation and exact-SHA baseline; R1A reconcile IAM/KMS/Organization, CRM/Tasks and Catalog/Files/Storefront (prior work retained); R1B Sales/Inventory/FX; R1C QR/Picking/Handover/Returns; R1D Intelligence/Scheduler/Radar/Reporting; R1E independent RM-EVT-FINAL (approved scope only) and separate Notification & Email Delivery capability review; R1Q positive and negative HTTP journeys, idempotency/CAS, authorization, DTO and error wire evidence. Each operation must link actual owner service, permission/object scope and executed tests before CLOSED. No new capability solely to fill matrix. Stable frontend contracts require explicit success/error/nullability/version/replay semantics. Production HOLD. No merge to main.

Open: semantic review, actual owner-service and permission mappings, per-operation evidence, public/OIDC reconciliation, actual CI pass on candidate. 


## Owner decision 2026-12-03 — first-class Event Builder
EVT (BPC-23) is a first-class business automation module with independent RM-EVT-FINAL assessment, not a Reporting or Intelligence submodule. All 25 existing canonical modules plus COMMON remain in the closure inventory, including Finance, GEO, Audit, Cross-domain, Marketing and Subscription. Each receives a separate scope/contract/implementation/evidence/admission assessment; post-MVP entries remain visible without automatic implementation authority. Notification & Email Delivery is a separately assessed EVT capability shared through explicit owner ports, not a duplicate domain registry entry. Marketing owns campaigns, CRM owns contact/consent, IAM owns identity messages. Advertising, external email and broader automation are product roadmap targets, not authorization to send now. Existing EVT-01 in-app/mock scope, 59 base BSR, historical evidence and release gates unchanged. PERF expansion remains frozen.

## Owner direction 2026-12-03 — One RM / integrated functional closure

RM is one productive modular business platform, not isolated CRUD modules. A module's independent closure is necessary but not sufficient for integrated backend closure. Use existing XD-R1 user-process-first contracts, 59 baseline BSR and approved extensions; no second workflow engine, release gate or scope denominator.

| Functional group | Owner modules / capabilities | Integration result |
|---|---|---|
| Foundation | IAM, KMS, Organization | trusted actor, tenant, key and location lifecycle |
| Customer work | CRM, Tasks, Files & Media Library | authorized customer, responsibility, task and media lifecycle |
| Offer | Catalog, Storefront, FX | consistent SKU, currency, price and publication |
| Commerce | Inventory, Sales, QR Commerce, Picking & Handover, Returns | one commercial/physical lifecycle and reconciled stock |
| Intelligent management | Intelligence, Scheduler, Radar, Reporting | committed facts, calculations, signals and authorized reports |
| Automation | Event Builder, Notification & Email Delivery | typed event, condition, audience, action, durable in-app/mock effect |

All 20 named functional directions are visible: 19 canonical owner modules and separately assessed EVT delivery capability. GEO, Audit, Finance, Cross-domain, Marketing and Subscription remain explicit canonical modules; COMMON remains shared kernel. Scope and evidence independent. Marketing and external email are future gated targets, not authorization to send.

Every provider-consumer edge must identify the business operation, owner method, input/output DTO and semantic version, tenant and object authorization, source of truth, transaction boundary, idempotency and concurrency rule, errors and forbidden effects, actual test and exact-SHA result. Use atomic same-DB owner commands where required; use committed canonical facts and durable receipts for approved asynchronous actions. No bypass of owner state, permissions, consent or KMS boundary. No duplicate order, stock, identity, event or delivery engine. No arbitrary rule execution.

Reconcile existing BUS, QR, employee responsibility recovery, analytical/report and approved EVT in-app/mock journeys using the actual service and HTTP contracts, positive/negative/concurrent/recovery evidence. Historical facts and rollback/replay must not create unintended sends or stock effects. Each module retains its own closure assessment; cross-domain acceptance verifies the complete user outcome with an independent oracle. No PASS inferred from source presence. Use existing gates; PERF frozen except defects/mandatory SLA; production HOLD.

## R1A.1A — IAM self-service contract reconciliation
17 existing Native auth/profile/session operations source-mapped to owner methods, admission semantics and test candidates in runtime reconciliation export. GET profile typed 404 PROFILE_NOT_PROVISIONED now explicit in OpenAPI (existing runtime behavior); PUT conflict already documented. Added real Native HTTP profile initialize/version update/stale conflict, cross-account isolation, foreign-session revoke rejection, self revoke and logout-all cookie test. No new endpoint or business semantics. Email-change cancellation positive evidence remains OPEN; all execution evidence pending exact SHA. KMS, Organization, IAM enterprise/RBAC and recovery not closed. PERF frozen; EVT independent closure retained.

## R1A.1B/C — Enterprise and invitation contract reconciliation
22 further Native operation mappings (39 cumulative); typed IAM_MEMBERSHIP_STATUS_CONFLICT replaces generic 500 for invalid membership transition, remains IllegalStateException-compatible. Existing repeated tenant suspend 403 and restore replay 204 unchanged. Export documents member suspend/restore and code redemption 409. HTTP journey covers enterprise replay, KMS/currency readiness, versioned invitation, cancellation/replay, cross-recipient denial, no grants on acceptance, CRM/Tasks/Inventory denied without grants, CRM grant/suspend/restore and tenant recovery. Legacy invitation list remains compatibility projection (not an expiry-aware authoritative invitation list); versioned list recommended. Additional enterprise, employee directory and full RBAC/recovery semantics remain open. No new routes or schema. Exact SHA pending; PERF frozen and EVT independent closure retained.

## R1A.1D/E — RBAC/personnel/hierarchy reconciliation
28 further source mappings (67 cumulative), not execution evidence. Fix missing closing parenthesis in previous exporter map (Radar run 47160744390 testCompile). Duplicate tenant role code now typed IAM_ROLE_CODE_CONFLICT under exclusive workspace fence, no schema change. Document personnel 404/409, reporting line 400/409 and role conflict. Extend enterprise HTTP journey with nondelegable management grant denial and immediate role deactivate/reactivate CRM access. Existing owner-only personnel, direct hierarchy and warehouse scope separate from functional grants. EVT preview source uses EVT_PREVIEW and owner-domain admission; no EVT/Reporting REST admission asserted. Sales/Inventory/Tasks positive cross-domain scope qualification, reporting/EVT service evidence, organizational locations, recovery and KMS still open. No new routes. CI pending. PERF frozen.

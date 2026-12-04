# RM-FAS-ALL-R1 — parallel frontend business API audit

Status: STARTED — initial source inventory only. No qualification or production admission asserted.
Baseline: ebfb6b0a2a670b8bf3ea5c7acbc2106f6e7b7770.
Authority: RM-FRONTEND-API-BUSINESS-AUDIT-R1, existing 59 BSR and approved extensions.

## Dispatch

FAS! ALL (including case-insensitive Cyrillic Фас! ALL) selects all existing execution waves. FAS! <module> selects an individual module. Parallel independent review is authorized; shared contracts, schema, owner services and cross-domain changes require coordination. This register is not an autonomous worker or CI execution mechanism.

| Track | Scope | First audit target / acceptance |
|---|---|---|
| A | IAM, Organization, KMS, COMMON, GEO | Employee lifecycle and personnel reopen, membership/RBAC and warehouse scopes, lifecycle revocation and KMS owner integration |
| B | CRM, Tasks, Files | Customer discovery/create/reopen/history, communication consent, task lifecycle and responsibility, media lifecycle |
| C | Catalog, Storefront, FX | FE-CAT-001, FE-STO-001..004, group reads, publication, generation-aware QR commands, price history and FX |
| D | Sales, Inventory | Order/reserve lifecycle, stock positions and movements, corrections, reconciliation, no-effect negatives |
| E | Buyer, QR, Picking, Handover, Returns | Checkout to fulfilment and physical return, stale QR, concurrent claims and recovery |
| F | Intelligence, Radar, Reporting, Scheduler | ABC/XYZ historical coverage and RM-R08, metrics, calendar/overdue queries and persisted report oracle |
| G | EVT, Notifications | Recipient lifecycle fencing, retry, consent and durable delivery, external proof separate |
| H | Audit, Cross-domain | Real user journeys, owner-table oracle, independent recovery and consistent error contracts |
| I | Finance, Marketing, Subscription | Existing MVP boundary and explicit post-MVP disposition; no speculative API additions |

## Initial source inventory (baseline only)

Controller files read directly at the pinned SHA. Annotation presence is not evidence of semantic review or execution; absence means NOT_AUDITED under the existing policy. These are initial samples, not all controllers or findings.

| Controller | Source audit marker | Mapping count (method annotations) |
|---|---|---:|
| IamEmployeeController | NOT_AUDITED | 4 |
| OrganizationLocationController | NOT_AUDITED | 7 |
| CrmCustomerController | NOT_AUDITED | 10 |
| TaskController | NOT_AUDITED | 13 |
| CatalogGroupController | NEEDS_REWORK — FE-CAT-001 | 2 |
| StorefrontOfferController | NEEDS_REWORK — FE-STO-002, FE-STO-003, FE-STO-004 | 15 |
| InventoryStockController | NOT_AUDITED | 8 |
| PickingController | NOT_AUDITED | 5 |
| IntelligenceController | NOT_AUDITED | 4 |

FE-CAT-001 remains an actual gap: CatalogGroupController has only group append and item assignment commands at this baseline. Existing spec records FE-STO-001 and FE-STO-002..004 repairs/candidate evidence; do not reset or promote these findings without required proof. Reissue intent fencing and exact-SHA qualification remain open in the existing spec.

Observed push workflow snapshot at baseline: 26 runs (2 successful, 5 in progress, 19 queued). Not GREEN; no audited promotion. Subsequent SHA requires its own checks.

## Integration and closure

- Start with NEEDS_REWORK, then unannotated, then SOURCE_REVIEWED; recheck stale AUDITED evidence. Do not infer a defect from annotation absence.
- Review discover/read/create/change/reopen/history/recover through actual owner service and persisted invariants; positive and negative native HTTP tests, tenant isolation, RBAC, typed Problem Details, paging and applicable concurrency/replay/restart.
- Maintain stable finding IDs and per-track evidence, reconcile existing OpenAPI and allowlists. Internal-only modules are qualified via owner-facing journeys, not invented REST.
- Independent fixes can proceed before intermediate GREEN. Before writing shared files re-read head and current blob; coordinate migrations, common DTOs, HTTP qualification and cross-domain services. No force push or gate weakening.
- SOURCE_REVIEWED is not executed proof; keep unresolved findings NEEDS_REWORK. AUDITED is derived only from complete applicable evidence and successful required exact-SHA checks. No production admission change.
- Each increment records source SHA, changed files, findings, tests actually executed, CI state and remaining work. Final consolidated FAS report requires all in-scope journeys and current evidence, not a controller count.

Next work: complete controller inventory at current head; prioritize FE-CAT-001 and open Storefront findings; independently review A/B/D/E/F/G/H and reconcile scope I. This document does not claim those workstreams are running unattended.

## R1.1 — Full controller inventory and FE-CAT-001 candidate

Pinned inventory baseline: 0b18117f25894dcd0943071f075c667474218374. All 69 Java *Controller.java files read; 347 explicit HTTP method mapping annotations (not runtime unique paths). 3 NEEDS_REWORK (CatalogGroup, StorefrontManagement, StorefrontOffer); 66 unannotated; no SOURCE_REVIEWED or derived AUDITED at that baseline. Package classes/mappings: autoorder 2/9, bootstrap 1/1, catalog 2/12, crm 9/61, files 4/23, fx 3/10, geo 1/4, iam 13/75, intelligence 1/4, inventory 5/28, organization 2/12, sales 18/56, storefront 3/23, tasks 5/29. Subsequent parallel Storefront/Radar commits supersede some source markers; do not interpret baseline counts as live status.

Candidate parent 61312e2402bd95879b1cba89f7354635326e9f59: FE-CAT-001 tenant-scoped CATALOG_READ group head/all-revision page, exact historical node detail, current or exact historical assignment (revision 0/null group when unassigned), current assignment in catalog item detail. Immutable parent revision retained; no DDL. Three qualification-only GET routes, explicit security allowlist, pinned routes, reviewed OpenAPI and HTTP regression source reconciled. Page and total share a statement snapshot; pages across requests are live. HTTP regression includes reopen, historical parent and assignment, invalid input, foreign actor denial and SQL parity. Expected native routes 333; foundation static operations 52. No tests executed by author. NEEDS_REWORK retained pending complete qualification including read-only role, independent tenant and concurrency evidence. Existing command errors and production HOLD unchanged.

## R1.2 — FAS ALL checkpoint and Inventory reconciliation discovery
Source baseline 019a48168e74019a5b1d65eca0c4d4889c0d2a1d. Storefront FE-STO-001..005 saved and awaiting actual execution, no repeat review without regression; Radar FE-RAD-001/002 saved, Catalog FE-CAT-001 saved. No confirmed AUDITED promotion. Current CI snapshot 23 workflows (16 queued, 7 pending); no qualified result asserted.

Track D: FE-INV-001 NEEDS_REWORK. Durable reconciliation runs had start/get/advance/fail/findings but no discovery after UI reload. Add GET /api/v1/tenants/{tenantId}/inventory/reconciliation/runs with optional RUNNING/COMPLETED/FAILED status, page >=0, size 1..100 default 20, descending started_at/id, live list (not frozen snapshot). Same existing TENANT_RBAC_MANAGE and INVENTORY_STOCK_READ admission; no stock mutation. Scoped missing run typed 404 RECONCILIATION_RUN_NOT_FOUND. Add Native HTTP test with real tenants, empty start, discovery, resume, completed/failed state, two pages, validation, cross-tenant denial, revocation and independent SQL no-effect checks. Runtime OpenAPI structural export only; reviewed static contract and actual execution remain open. Reconcile outdated NativeRuntimeContractQualification counters against actual frozen inventory: 334 routes, 327 session, 193 unsafe, 1188 admission assertions. No DDL or production enablement.

Next independent gaps for audit: FE-INV-002 stocktake discovery and state errors (source-confirmed missing collection; no implementation yet); FX auto draft/approval/revocation/simulation discovery (read model absent, verify approved scope before adding); IAM/CRM/Tasks/Files and other tracks retain their existing qualification checkpoints. All waves stay in scope; do not assert all modules audited after this bounded increment.

## R1.3 — parallel D.2 and C.2 candidate repairs
Baseline aaed6b742c4f4d1411761f9805ec53ebcf83ff12. Prior CI snapshot 26 runs (25 queued, 1 pending); no promotion. FE-INV-002: stocktake discovery GET collection, bounded live header list by location/status, same tenant-wide INVENTORY_STOCK_READ as existing detail. Existing strict warehouse command scope unchanged. Typed expected 409 and missing 404; invariant failures retain 500. Existing native commerce journey adds no-delta stocktake with reopen, uncounted post rejection, stale line CAS, exact post replay, terminal denial, SQL proof of no fake movement. Actual adjustment/cancel/recount, role/warehouse qualification and reviewed OpenAPI remain open.
FE-FX-001: owner-only GET policy-revisions (own PRODUCT drafts, canonical digest recovery, existing STOREFRONT_OFFER_MANAGE) and GET activations (current owner stop discovery even after currency disable). Only metadata, no execution admission or raw payload; exact digest response paths reviewed for purpose. Existing signed actor PG scenarios extend approval/revocation reads. Simulation discovery and native HTTP journey/static OpenAPI still open. 337 Native routes, 330 session, 193 unsafe, 1197 admission assertions. A.1/B.1 initial controller source checked, no full closure; D.3/E/F/G/Q open. No test execution claimed. No AUDITED promotion until exact evidence.

## R1.4 — B.1 CRM lifecycle error recovery candidate
FE-CRM-001: missing scoped contact during update/archive/restore fell into generic IllegalStateException; now uses existing CRM CONTACT_NOT_FOUND (404). Customer restore distinguishes missing scoped identity (404) from stale version/state (409) under parent row lock. Existing contact parent-before-child lock order retained. New Native HTTP PG scenario: create company/contact, update, archive contact/customer, rediscover archived metadata, deny restore under archived parent and stale version, restore customer without implicitly resurrecting archived contact, explicit contact restore, foreign tenant mutations rejected, independent event counts and versions. No new routes or DDL. Customer/Contact controller NEEDS_REWORK pending execution and remaining consent/contract/PII/full API audit. Sales, warehouse returns, picking queue, intelligence and employee controller inventory reviewed at source boundary only, no qualification claimed.

# RM-FAS-ALL-R1 — parallel frontend business API audit

Status: STARTED — initial source inventory only. No qualification or production admission asserted.
Baseline: ebfb6b0a2a670b8bf3ea5c7acbc2106f6e7b7770.
Authority: RM-FRONTEND-API-BUSINESS-AUDIT-R1, existing 59 BSR and approved extensions.

## RM-FAS-FINAL — owner-directed MVP closure mode

Mandatory for every FAS invocation, parallel chat, implementation task and scheduled FAS task. Supersedes exploratory next-work suggestions; existing normative security, qualification and product-scope gates remain binding.

1. Freeze MVP expansion. The scope is the existing 59 mandatory BSR scenarios and previously approved extensions. No new capability, domain, speculative route, schema expansion or post-MVP work merely to improve completeness. Necessary repair of a confirmed deficiency in an already-approved journey is allowed; document the requirement and finding ID before changing behavior. Unapproved scope is OUT_OF_SCOPE, not silently implemented.
2. Read the canonical [FAS audit register](../reviews/RM-FAS-AUDIT-REGISTER.md), current base_dev HEAD, existing module reports, outstanding findings and exact-SHA CI before starting. Prioritize existing confirmed defects and execution blockers; do not repeat saved repairs absent new evidence. Independent remediation may continue before intermediate GREEN without waiving required checks.
3. Close existing business journeys end to end: controller/DTO -> native HTTP admission -> owner service -> transaction -> persisted invariant -> cross-domain effect. Review positive, negative/no-effect, isolation, current RBAC, discovery/reopen/history, version/replay, concurrency and recovery as applicable. Internal-only modules use owner-facing journeys, not invented public APIs. Reconcile reviewed OpenAPI and security allowlists.
4. Promote each actually qualified operation and controller immediately to derived AUDITED in the register, independently of unrelated work. Every applicable route, finding and business journey must have verified required execution at the accepted exact SHA. SOURCE_REVIEWED, saved changes, green unrelated workflows, queued/cancelled checks and manually claimed PASS are not proof. Do not add AUDITED to the BusinessApiAudit source enum or weaken admission.
5. Record every increment's SHA, scope, findings, changes, actual tests, run/job/attempt and artifact evidence, limitations and next action in the module report and update the single canonical register. For each closed module publish a final conclusion with controller/route denominator, verified count, scenario evidence, resolved findings, exclusions, dependencies, current CI and backend/frontend readiness verdict. Module AUDITED requires all in-scope controllers and owner journeys; production admission is separate.
6. Resume from the register, not from a fresh broad audit. Preserve still-applicable verified records. Reopen affected rows for relevant source/contract/test/dependency changes or regression; retain historical evidence and require current exact-SHA admission. Never treat a stale claim as current qualification.
7. Coordinate parallel writes: re-read branch HEAD and shared file blobs, merge only the intended row/section, use expected-SHA non-force ref update, retry on contention after re-reading. No overwriting other module results, no force push, no gate weakening.

Canonical registry: docs/reviews/RM-FAS-AUDIT-REGISTER.md. Module reports provide detailed evidence; registry is the authoritative consolidated index. Every FAS task must consult and maintain it. No autonomous execution or cross-chat state mutation is implied by this policy.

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

## Owner-directed closure mandate — RM-FAS-CLOSURE-R1

Applies to every FAS! invocation, FAS! ALL, all tracks A–I, parallel work items and subsequent increments. Read this register and RM-FRONTEND-API-BUSINESS-AUDIT-R1 before selecting work. This is a completion mandate, not a new MVP, a new autonomous worker, or a production admission.

1. Freeze approved MVP scope (59 BSR plus already approved extensions). Repair confirmed gaps within that scope; no speculative features or artificial REST for internal modules. Record out-of-scope items separately.
2. Finish existing findings first. For saved repairs awaiting qualification, inspect their actual CI/evidence before repeating source work. A genuinely independent repair may continue without intermediate GREEN; never skip required functional/security checks or relax final admission.
3. Qualify complete existing business journeys, including applicable discovery, create/change, reopen, history, terminal states and recovery. Trace route/actor/DTO/validation/RBAC/tenant scope through owner service, transaction and independent persisted invariants. Include positive, negative/no-effect HTTP tests, OpenAPI/allowlist reconciliation and applicable PostgreSQL concurrency, replay, restart or real infrastructure checks.
4. Promote each fully qualified operation and controller immediately to derived AUDITED in the central evidence register below. No manual AUDITED source annotation. Controller closure requires every applicable operation and complete associated journeys; source review, committed repair, queued CI or a skipped required test is not proof. Record successful applicable exact-SHA evidence, workflow run/attempt, case identifiers and artifact checksums.
5. Exclude still-applicable AUDITED scope from the active manual audit queue; reopen only the impacted routes, journeys and dependencies when relevant changes or regressions invalidate evidence. Preserve earlier verified scenarios; unrelated changes alone do not require a new manual audit and do not waive current exact-SHA admission. If impact is uncertain, fail closed and re-review.
6. Every module/track must issue a final written conclusion with inventory denominator and counts, scenario coverage, closed/open finding IDs, cross-domain dependencies, source/evidence SHA, executed tests, CI and outstanding blockers. Internal-only modules close via qualified owner-facing journeys; approved post-MVP exclusions must be explicit. Module CLOSED requires complete applicable scope with no unresolved in-scope findings or missing required evidence. Partial completion must not be called CLOSED.
7. Update this single register after each increment. Before changing it, re-read current base_dev and blob SHA, merge other tracks' entries without overwriting evidence, retry on conflicts without force push. Domain reports are supporting evidence linked here, not independent sources of closure status. Work item completion reports must identify the next unresolved target or explicitly state module CLOSED.

### Central closure evidence register

One row per operation/controller (and one module summary per module); use stable fully qualified controller names plus HTTP method and canonical route where applicable. Source markers are separate from effective audit status. Allowed effective states: NOT_AUDITED, NEEDS_REWORK, SOURCE_REVIEWED, AUDITED; module states OPEN, CLOSED, or documented NOT_APPLICABLE for excluded scope. A pending repair stays NEEDS_REWORK until its finding is verified. No verified AUDITED entries are asserted by this mandate itself.

| Module / controller / route | Effective status | Findings / journeys | Reviewed SHA | Accepted exact SHA | Executed test cases / run attempt | Artifact SHA-256 / evidence link | Remaining blocker / impact |
|---|---|---|---|---|---|---|---|
| No accepted entries recorded by this mandate | — | — | — | — | — | — | Populate only with verified evidence |

### Module closure summary

Initial checkpoint for this mandate; OPEN denotes absence of accepted final module closure in this register, not a claim that functionality is absent. The earlier historical inventories remain intact and are not live counts. Each track must replace its pending summary with per-module totals and linked final conclusions as evidence is accepted.

| Track | Modules | Closure | Final conclusion / evidence |
|---|---|---|---|
| A | IAM, Organization, KMS, COMMON, GEO | OPEN | Pending per-module reconciliation |
| B | CRM, Tasks, Files | OPEN | Pending per-module reconciliation |
| C | Catalog, Storefront, FX | OPEN | Pending per-module reconciliation |
| D | Sales, Inventory | OPEN | Pending per-module reconciliation |
| E | Buyer, QR, Picking, Handover, Returns | OPEN | Pending per-module reconciliation |
| F | Intelligence, Radar, Reporting, Scheduler | OPEN | Pending per-module reconciliation |
| G | EVT, Notifications | OPEN | Pending per-module reconciliation |
| H | Audit, Cross-domain | OPEN | Pending per-module reconciliation |
| I | Finance, Marketing, Subscription | OPEN | Reconcile approved MVP boundary and explicit exclusions |

Overall FAS completion requires reconciled current controller/route inventory, all applicable module conclusions, existing MVP journey coverage and successful required integrated exact-SHA qualification. Production admission remains separate and unchanged.

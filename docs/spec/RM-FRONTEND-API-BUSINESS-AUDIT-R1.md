# RM-FRONTEND-API-BUSINESS-AUDIT-R1

Source baseline d733d3a87ef8ef7e0117e28887c308de87520820. Reuse Native HTTP journey suite and exact-SHA qualification; no new security admission or feature scope. Source review is not executed proof.

## Policy
Review the complete user outcome, not controller count: discover -> read -> create/change -> reopen -> history -> recover. For each route and actor record actual service, domain/object scope, request/response, validation, error contract, paging, version/idempotency, business invariant, negative/no-effect and actual HTTP case. Fixture setup may use internal ports only where explicitly documented; the action under audit must use real MVC HTTP with session/CSRF, not a mocked owner. Use PostgreSQL independent owner-table oracle, concurrency and restart where applicable. Public/OIDC/browser and real external delivery remain separate gates.

BusinessApiAudit is metadata, not authorization. NEEDS_REWORK wins over method-level review; unannotated is NOT_AUDITED; SOURCE_REVIEWED is not a pass. AUDITED must be derived from reviewed complete business/route evidence and actual exact-SHA successful required tests, not a manually asserted source flag. Controller closure requires all applicable operations and cross-domain journey evidence. Existing structural exporter includes audit status, findings, journeys and NOT_ASSERTED execution. Do not change production enablement. No weakening CI.

## Owner-approved invocation pattern — «Тигр, фас!» (TIGER-FAS)

The canonical short command «Фас!» (case-insensitive, e.g. «фас! Storefront»; legacy «Тигр, фас!» remains an alias) in the RM project invokes the active frontend business API audit and remediation loop, not merely a report. A named module/controller/route narrows the scope; otherwise resume from outstanding findings and continue through the existing execution waves.

1. Inventory real user-facing API routes and their current business audit evidence. Prioritize NEEDS_REWORK, then NOT_AUDITED and SOURCE_REVIEWED. Skip an AUDITED operation only when its qualification is still applicable to the current source and dependencies; stale evidence requires review again.
2. Follow the complete user journey from HTTP controller and DTO through authorization, actual owner service, transaction, persistence and cross-domain effects. Inspect discovery, read-after-write, history, state transitions, validation, errors, paging, permissions and applicable replay/concurrency/recovery.
3. For a confirmed defect, retain or assign NEEDS_REWORK with a stable finding ID. Repair the actual business process from API to service/persistence as needed within approved product scope; do not mask it with a controller-only workaround. Add or expand a complete positive and negative HTTP journey test with independent PostgreSQL assertions where applicable, and reconcile OpenAPI.
4. Repeat review and repair for open findings. Work in bounded increments on base_dev; preserve all existing qualification gates. Do not wait for intermediate GREEN where independent work can proceed safely. Never invent execution results or waive failed checks.
5. Mark SOURCE_REVIEWED when source review is complete but exact-SHA qualification is pending and no known defect remains. Keep NEEDS_REWORK when a known defect remains unresolved; a saved patch alone is not closure. Promote to AUDITED only when all applicable findings and required semantic, HTTP and integration evidence are closed and verified at the candidate SHA. AUDITED is the derived qualification status in the audit evidence, not a self-awarded annotation. A controller is AUDITED only when every applicable route and complete journey is qualified.
6. At the end of each invocation report audited scope, fixed/open findings, tests, commits, actual CI state and the next highest-priority target. Do not claim production admission from audit status alone.

The command authorizes audit and necessary remediation within existing approved scope, not new product capabilities, weakened security or production deployment. No artificial public API for internal-only services.

## First findings (confirmed by controller and owner service source)
| ID | Controller | Gap | Acceptance |
|---|---|---|---|
| FE-CAT-001 | CatalogGroupController | No group tree/current revision or item assignment read contract; CatalogQueryService.Details has no group assignment | Authenticated tenant-safe historical/current reads; reopen tree and assignment, revision/tenant/permission negatives |
| FE-STO-001 | StorefrontManagementController | Single storefront per tenant (uk_store_tenant); GET needs a previously known storefront UUID | Discover current storefront by tenant without creating another; absence, unauthorized, isolation, reopen |
| FE-STO-002 | StorefrontOfferController | No offer collection/search, only detail by UUID | Bounded tenant-scoped listing/filtering, deterministic pagination, reopen published/draft/hidden offers, authorization |

Existing ready/reverse picking HTTP journeys now exercise catalog discovery/detail/prices, group append/assignment, storefront and offer detail read-after-create and denied foreign actor reads. Existing SQL, checkout, picking, return and recovery checks retained. This is test source only; no execution evidence yet. Group read and storefront discovery remain gaps, no route added.

## Execution waves
A Foundation IAM/Organization/KMS/COMMON/GEO; B CRM/Tasks/Files; C Catalog/Storefront/FX; D Sales/Inventory; E Buyer/QR/Picking/Handover/Returns; F Intelligence/Radar/Reporting/Scheduler; G EVT/Notifications; H Audit/Cross-domain; I explicit post-MVP Finance/Marketing/Subscription disposition. Use existing 59 BSR and approved extensions, not a new MVP denominator. Each wave: review, gap fix within scope, positive/negative HTTP journey, independent persisted invariants, OpenAPI reconciliation, exact-SHA proof, aggregate status. Internal-only modules evaluated through owner-facing journeys, not artificial REST endpoints.

Production HOLD until existing admission gates pass.

## FAS — Storefront recovery increment

FE-STO-001 candidate repair: GET /api/v1/tenants/{tenantId}/storefront returns the existing zero-or-one collection; no duplicate storefront creation or new lifecycle. FE-STO-002 candidate repair: GET /api/v1/tenants/{tenantId}/storefront/offers with optional state and catalogItemId, page >= 0, 1 <= size <= 100 (default 20), stable ID ordering, BusinessHttpPage response. Both require existing native session and STOREFRONT_OFFER_MANAGE via owner service. Empty collection/page is success, foreign actor denied. Existing command behavior unchanged. Route/security inventory expands by two GETs, negative admission checks by six. Existing commercial HTTP journey now includes empty discovery, rediscovery, state/item filter, empty second page, invalid parameters and foreign actor denial. Keep NEEDS_REWORK pending actual exact-SHA qualification and full controller review; no AUDITED claim. Static reviewed OpenAPI and populated pagination/revocation evidence remain open. Production HOLD.

### FAS Storefront — discovery contract and snapshot consistency
Count and page now use a single SQL statement snapshot, including an out-of-range page. Static Native foundation OpenAPI describes both collection endpoints; existing reflection test covers their DTOs and query parameters. Existing positive picking journey adds two distinct offers, page size one, draft filtering, SQL count parity and immediate permission revocation/restoration with the same employee session. No new route or gate weakening. Known discovery repairs remain NEEDS_REWORK until executed qualification. Other storefront state transitions, public card/media and controller-wide evidence remain open.

### FAS Storefront — lifecycle and typed conflicts
FE-STO-003: expected storefront/offer/QR state conflicts previously fell through to generic IllegalStateException -> 500. Introduce enum-backed StorefrontConflictException (IllegalStateException-compatible) and explicit RFC 9457 409 mapping; preserve generic 500 for unknown invariant errors. Extend actual seller HTTP journey with stale storefront/offer versions, pause/resume, blocked publication while store paused, fresh same-state storefront replay, price history and SQL count parity, hidden/paused offer and republish. Existing checkout offer remains unchanged. Unit test checks every new typed conflict and non-disclosure. No new route or migration. Static command OpenAPI and executed qualification remain open.
FE-STO-004 OPEN P0: QR revoke currently accepts only expected QR row version, which resets to zero at every generation. A delayed revoke carrying a distinct request key and old version can target a newer active alias. Qualify generation-aware revoke (including durable receipt semantics and stale command negative test); do not treat current request-key replay as protection for a distinct delayed command. Keep controller NEEDS_REWORK. No production admission.

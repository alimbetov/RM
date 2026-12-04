# RM-FRONTEND-API-BUSINESS-AUDIT-R1

Source baseline d733d3a87ef8ef7e0117e28887c308de87520820. Reuse Native HTTP journey suite and exact-SHA qualification; no new security admission or feature scope. Source review is not executed proof.

## Policy
Review the complete user outcome, not controller count: discover -> read -> create/change -> reopen -> history -> recover. For each route and actor record actual service, domain/object scope, request/response, validation, error contract, paging, version/idempotency, business invariant, negative/no-effect and actual HTTP case. Fixture setup may use internal ports only where explicitly documented; the action under audit must use real MVC HTTP with session/CSRF, not a mocked owner. Use PostgreSQL independent owner-table oracle, concurrency and restart where applicable. Public/OIDC/browser and real external delivery remain separate gates.

BusinessApiAudit is metadata, not authorization. NEEDS_REWORK wins over method-level review; unannotated is NOT_AUDITED; SOURCE_REVIEWED is not a pass. AUDITED must be derived from reviewed complete business/route evidence and actual exact-SHA successful required tests, not a manually asserted source flag. Controller closure requires all applicable operations and cross-domain journey evidence. Existing structural exporter includes audit status, findings, journeys and NOT_ASSERTED execution. Do not change production enablement. No weakening CI.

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

# RM-FAS-CATALOG-R1 — FINAL closure checkpoint

Status: NEEDS_REWORK / QUALIFICATION_PENDING, not a final AUDITED conclusion.
Reviewed parent: ed076750946b4249257e591607693f5bfc0648d1. Approved scope: existing PRODUCT/SERVICE catalog editor, immutable group revision/assignment, publication and price history; no MVP additions.

## Existing findings
FE-CAT-001 saved group discovery and historical/current read candidate retained; no repeat implementation. Earlier candidate 87cb5f666b6e4a884439494f7db660429733d73d had cancelled Domain Security run 47261562786 and cancelled Exact-SHA run 47261562918; W2-W5 run 47261562833 succeeded but is not full controller proof.
FE-CAT-002: expected stale group append or assignment revision reaches generic IllegalStateException -> 500. Existing editor recovery requires stable 409. Introduce enum-backed CatalogGroupConflictException and explicit RFC 9457 handler; no message matching or global 500 change. Reconcile command OpenAPI 409. No new routes, DDL, permissions or production flags.

## Controller denominator and evidence
- CatalogGroupController: 5 mappings (GET collection, GET group revision, GET assignment, POST group, PUT assignment), NEEDS_REWORK; FE-CAT-001/002. Existing MVC journey now tests stale group/assignment 409 and SQL no-effect. CatalogQualificationTest.twoTenantCatalogSkuPricePublicationAndReadOnlyBoundary extends owner-verified service proof: independent tenants, same human with read-only role in B, own scoped reads, foreign object denial, denied writes, SQL counts. postgresCatalogGroupAssignmentOneRevisionWins adds independent service transactions, exact one committed assignment, typed loser and SQL oracle.
- CatalogItemController: 10 mappings (search/detail/prices/history/create/model/translation/price/publish/archive), NOT_AUDITED as a complete controller; existing service tests retained. Current detail assignment projection exercised by group/read tests. Files-owned gallery controllers remain separate dependencies.

Execution in this increment: no Maven/PG execution available via connector. No accepted run/job/attempt or artifact checksum for these new cases. Existing prior successful W2-W5 run is not imported as accepted controller evidence. Current exact SHA must qualify; no AUDITED promotion. Remaining blockers: actual HTTP/PG evidence, concurrent same-code group append (unique constraint collision classification remains to inspect), full item lifecycle/error matrix, and independent contract/runtime evidence. No production admission. Frontend can inspect candidate contracts but cannot treat this module as fully qualified. Canonical register updated.

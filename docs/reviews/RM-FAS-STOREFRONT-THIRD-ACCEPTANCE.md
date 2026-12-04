# RM-FAS-STOREFRONT-THIRD-ACCEPTANCE — R10.1–R10.3 / THIRD-Q

Status: PARTIAL / QUALIFICATION_PENDING. Issue #27 remains OPEN. Existing approved SELLER_OFFER_DISCOVERY and seller commercial/product QR journeys only. No new scope.

Accepted evidence SHA: 229927bb5d7b4cd392b050d4dcbfed19cd109f19. Reviewed HEAD: a13e036c0fe0bcce8a345fe3294e0d6348f9d052. All 25 push workflows on accepted SHA verified successful, including Domain Security, Development Admission and Exact-SHA Admission. [W3 PG 47288594867 / 144891222740 attempt 1](https://github.com/alimbetov/RM/actions/runs/47288594867/job/144891222740); [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47288594867/artifacts/15819811068) SHA-256 `9d13900fb56ada4d0ae2f9c693565b2d5df3b679bb7fabd2ba548ab6e154616b`. Verifier PG_REQUIRED_CASES_PASSED 20/20; native 5/5 and management 16/16, zero failures/errors/skips. Native report SHA-256 573a100ad45d11f7a563a4cffaecefe6fed3ff1a6d5cd4e670bd99d466c545a7; management ea99c5732a2cd4f3f8396688e0316e56893056f48a3d24a65877198f0374e4c2. Archive digest is GitHub metadata; ZIP not independently downloaded. Reviewed exact-SHA HTTP and owner service source; reflection checks reviewed foundation paths, parameters and DTOs. Storefront source, contract and service tests unchanged since accepted SHA. Subsequent changes concern Sales order QR conflict typing and added inventory, order QR and file-upload test assertions outside bounded accepted operations. Current release qualification separate. Intermediate d8f2528 W3 PASS corroborative only; mandatory admission cancelled.

| Route | Disposition | Evidence / residual |
|---|---|---|
| `GET /api/v1/tenants/{tenantId}/storefront/offers` | AUDITED | state/item filters, two-page discovery, empty-page total, invalid input, revoked MANAGE, dual-tenant empty list and SQL count |
| `GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}` | AUDITED | reopen, buyer and revoked MANAGE denial, dual-tenant foreign ID and missing ID typed 404 |
| `PUT /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price` | AUDITED | stale 409, dual-tenant 404, SQL history; StorefrontManagementQualificationTest.offerVersionCasAndCheckoutSnapshotStayImmutable; sellerEditR1EmployeePriceAndPublisherRolesCannotRewriteCommittedOrders; concurrentSellerPriceUpdateAndCheckoutCannotMixCommercialSnapshot; sellerR0PgPriceUpdateCommitsBeforeRoleRevokeKeepsOneRevision; sellerR0PgRoleRevokeCommitsBeforePriceUpdateWithoutHistory |
| `GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context` | AUDITED | missing context typed 404, authorized employee read, buyer 403, scoped missing and foreign object 404, SQL singleton context |
| POST collection | QUALIFICATION_PENDING | reconcile native display creation ineligible/missing catalog and missing storefront errors/no-effect |
| POST approve-kzt | QUALIFICATION_PENDING | approved KZT and stale version proven; reconcile state/currency negatives and role boundary with R04 |
| POST publish | QUALIFICATION_PENDING | publish/reopen proven; complete offer-specific stale/state/eligibility and no-effect matrix |
| POST pause | QUALIFICATION_PENDING | positive and checkout denial; invalid transition and permission/no-effect |
| POST hide | QUALIFICATION_PENDING | positive and repeated 409; role/no-effect matrix |
| GET price-history | QUALIFICATION_PENDING | SQL history and scoped 404; page bounds and current grant denial |
| PUT commercial-context | QUALIFICATION_PENDING | initial, stale, no-op; changed revision and concurrent writer |
| GET qr | QUALIFICATION_PENDING | reprint proven; absent/revoked and current grant denial |
| GET qr/status | QUALIFICATION_PENDING | empty/current/revoked, scoped 404 and grant denial; reconcile latest-generation invariant |
| POST qr | QUALIFICATION_PENDING | issue/bypass denial; HTTP exact replay and negative no-effect |
| POST qr/revoke | QUALIFICATION_PENDING | generation fence, replay and concurrent PG proven; previous-binary historical receipt migration unproven |
| POST qr/reissue | QUALIFICATION_PENDING | fencing, replay, cross-tenant HTTP and PG race proven; previous-binary historical receipt migration unproven |

Residual entries are evidence reconciliation targets, not confirmed production defects. Historical receipt test inserts independently reproduced legacy fingerprints, not previous-binary populated upgrade. Coordinate R03/R04 and shared HTTP suite. No tests independently run by author; no production/test/gate changes. Offer 4/16; module 11/23 operations, 2/3 controllers. Finding acceptance bounded, not global closure. Frontend qualification pending; production HOLD.

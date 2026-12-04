# RM-FAS-SALES-R1 — FINAL checkpoint R1.2E/F

Reviewed parent: 47cf0ba1dc49f66fd34c8c13dee9c50f4d4429b9. Status NEEDS_REWORK / QUALIFICATION_PENDING. Existing approved seller order confirmation, cancellation, fulfillment and secure QR handover boundary; no new MVP capability.

## FE-SAL-001 — expected state denial returned 500
Source-confirmed: SalesInventoryCommandService threw generic IllegalStateException for non-confirmable state, non-cancellable state, reverse-pick prerequisite, non-ready fulfillment and required QR pickup proof. The shared handler deliberately maps unknown IllegalStateException to 500. Introduce explicit SalesOrderConflictException with stable codes and 409 RFC 9457 mapping. Retain existing diagnostic text for service callers. Keep underlying state predicates, lock ordering, authorization, reservations, ledger writes and all invariant failures unchanged. No routes, migrations or production flag changes. Existing OIDC command adapter also uses this service.

## Scope and evidence
SalesOrderController: six routes — GET collection, detail, events; POST confirm, cancel, fulfill. NEEDS_REWORK until all relevant journeys are qualified. SalesAuthenticatedCommandController: two OIDC compatibility commands, no complete audit claimed. Other sales-owned Buyer/QR/Picking/Handover/Returns controllers remain separate registered modules, not counted as closed.
Tests: RmHttpErrorHandlerTest.sellerOrderLifecycleConflictsAreTypedAndSafe (all five stable 409 codes, safe diagnostics, no-store, invariant 500); extend IamNativeHttpQualificationTest shared assertPickerOffboardingAndRehire (normal and reverse journey) at READY_FOR_PICKUP: ordinary confirm/cancel/fulfill return typed conflicts; verify independent PostgreSQL tenant-wide sales/inventory/IAM fingerprints unchanged, and order version unchanged on both DB profiles. Existing secure picking/handover logic continues. No test execution asserted by author.

## Remaining work
Actual exact-SHA HTTP/PG evidence, standard fulfillment and cancellation/replay/terminal cases, scoped missing order semantics, complete read/filter/history contracts and reviewed static OpenAPI for Sales, independent tenant/warehouse scope and concurrency proof. No accepted workflow run/job/attempt or artifact checksum for this increment. No AUDITED promotion. Frontend readiness QUALIFICATION_PENDING; production HOLD unchanged. Canonical register updated. This is an interim module report, not a final conclusion.

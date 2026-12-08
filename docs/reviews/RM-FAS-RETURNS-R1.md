# RM-FAS-RETURNS-R1 — source audit and conflict/replay correction

Source SHA: 9961ece31c9d125d47c637784852cfd979acaa22. Approved MVP only; production HOLD. Issue R03 shared with QR/Picking/Handover. No new routes, schema, permissions or feature activation.

## Route inventory (0/15 accepted AUDITED)

| Controller | Existing operations | Status |
|---|---|---|
| BuyerReturnController | GET list/detail; POST claim by order QR, reception-proof | SOURCE_REVIEWED / QUALIFICATION_PENDING (4) |
| SellerReturnController | GET list/detail; POST review, approve, reject | SOURCE_REVIEWED / QUALIFICATION_PENDING (5) |
| WarehouseReturnController | GET list/detail; POST receive, inspect, post, quarantine/resolve | SOURCE_REVIEWED / QUALIFICATION_PENDING (6) |

## Confirmed findings and candidate correction

- Expected claim, review, proof, physical and quarantine state/version/idempotency conflicts threw generic IllegalStateException, which RmHttpErrorHandler maps to 500. Reuse existing CommercialConflictException typed 409 handler for 22 explicitly identified codes. Missing source receipt, missing physical evidence and stock/ledger invariants retain existing handling; no broad message-based mapping.
- SalesReturnPhysicalService.inspect/post replay checked actor, key and other payload fields but omitted expected version. Require original transition version (4 for inspection, 5 for posting), matching existing immutable response versions and receive/quarantine replay strategy. Exact retry remains supported, changed version is conflict.
- Added actual native HTTP assertions to existing completed handover/return journey for changed claim payload, stale review, changed inspection version and changed posting version, with unchanged SQL invariant checks. Existing enum handler test covers added codes. Candidate tests NOT RUN by author.

## Existing source evidence

CORE-RET-01: completed order lock, immutable handover quantity and sum of claims excluding rejected/cancelled; qr07R0ConcurrentPartialClaimsCannotExceedFulfilledQuantity.
CORE-RET-02: permission, self-approval denial, proof digest rotation/consumption; qr07R1ConcurrentApproveAndRejectCommitExactlyOneDecision, qr07R25ProofRejectsForgeryAndRotationAndConsumesOnce.
CORE-RET-03/05: receive/inspect/post transactions, one linked stock credit; qr07R2RestockPostsOneLinkedStockMovementOnlyAfterInspection, qr07R2JvmHardCrashBeforePostCommitRollsBackAndRetryPostsOnce, qr07R2JvmHardCrashAfterPostCommitReplaysOriginalMovement, qr07R2TwoIndependentJvmsCannotDoubleRestockOneReturn.
CORE-RET-04: both commit orders, distinct/identical keys, changed inputs, rollback, crash, shared SKU and strict identity suites in QrWarehouseHandoverQualificationTest. Existing native HTTP happy-path covers create/review/approve/proof/receive/inspect/post and posting insert rollback. Dedicated QR07 PG workflow exists; exact-SHA candidate execution not yet accepted.

## Remaining

P0: PostgreSQL and native HTTP candidate execution, exact-SHA XML/SQL/artifact acceptance. Complete six read routes, reject and quarantine resolution actual HTTP positive/negative cases, proof issue recovery, wrong warehouse and post/inspect phase error classification, cross-order tenant request-key races, reception crash/replay, consistent read snapshot under concurrent transitions, OpenAPI/frozen inventory reconciliation and historical evidence review. Buyer cancellation and policy discovery noted as absent in RM-HTTP-C2; reconcile approved MVP boundary before implementation; no refund/payment scope added. No AUDITED promotion. NEEDS_REWORK / QUALIFICATION_PENDING.

## R1.1–R1.8 second candidate

Source 39650ae5a748c67355b31a715708b06738298cf6. Six actual HTTP GET routes, successful REJECT and capacity reuse, DISPOSE of quarantined stock, unauthorized/changed-command replay checks, lost proof response recovery by rotation, reception insert fault rollback and exact replay added to native journey. Detail projection now reads summary, lines and events in one SQL snapshot, preserving DTO shape. Proof rotation checks affected row count. No raw proof persistence, new route, new migration or MVP expansion. Candidate execution NOT RUN. Independent JVM reception hard crash, cross-order key race, concurrent read test, full OpenAPI/error matrix and accepted exact SHA remain open. HTTP RESTOCK quarantine branch remains to qualify separately. No AUDITED promotion.

## R1.9 A–D candidate

Source 676ce9c6a5818733cc1dd0a0a9e5eda1c52491fb. Separate 64-stripe namespaces for claim and proof key serialization, after source ownership/row lock. Migration 0300 adds bounded stripes and immutable tenant-scoped proof key history; backfills current keys (older overwritten keys cannot be reconstructed). No raw proof storage. PostgreSQL test candidates cover two different buyers/orders using one tenant key, historical key reuse across returns, reception hard halt before/after commit and independent signed JVM retry (proof delivered only via stdin). SQL assertions cover state, proof consumption, receipt identity, event cardinality and unchanged stock/handover. Native invariant inventory includes proof keys and quarantine tables. Execution and populated upgrade pending; old-generation history before migration cannot be recovered. R1.9E–G and R1.Q remain open. No AUDITED promotion.

## R1.9 E–G candidate

Source c476369d8b3e013ae504269aec8138e5b09f136b. Added native RESTOCK quarantine variant with positive, denial, replay and opposite action assertions, zero quarantine balance and linked sellable movement. Added PostgreSQL detail reader while review write is uncommitted and after commit, checking complete state/event/line projection. Added standalone reviewed Returns OpenAPI candidate for all 15 existing operations and required DTO/route parity in NativeOpenApiQualificationExport. No new routes. No execution or artifact admission; deterministic overlap during the single SQL read, migration upgrade and full error matrix remain qualification tasks.

## R1.Q evidence admission candidate

Source 9f91449eb7c57ed610637dcb98b2ee26cdf0300e. Existing mandatory QR07 workflow now verifies named R1.9 service cases and native cases including reviewed OpenAPI 15/15, and includes an isolated populated PostgreSQL upgrade job. Historical binary 676ce9c6 seeds a rotated/consumed generation-2 proof before migration 0300. Candidate migrates the same database and verifies retained historical proof, request, reception fingerprints, current-key backfill and immutable key guard. The exact-SHA manifest now requires its third artifact. QR07 targeted timeout increased from 20 to 35 minutes to accommodate independent JVM tests; no gate removed. Historical already-overwritten proof keys cannot be reconstructed. All candidate execution pending. No AUDITED promotion, no new API, no new migration.

## R1.QA workflow admission repair

Run 47379326600 at be2c9ca5 failed before scheduling any job (zero jobs, zero artifacts). Source review identified unsupported job.services context at job env level; moved it to the two SQL step env blocks and synchronized reviewed workflow blob. No test or gate removed. Runtime admission remains pending; do not infer a service regression from this pre-job failure.

## R1.QB — actual bounded command admission

Exact source `d8cfac83bc8cdf4a37ea104f3ed1b8a7978ed395`. QR07 targeted [47423029673 / 145356244827](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244827) attempt 1: 90/90, no skips/errors/failures; RET04-D 24, E3A 24, E3B 8; CORE-RET-04 56/56 and E6C lineage 56. R1.9 service named six passed, including cross-order collision, historical proof key, reception pre/post commit halt and concurrent detail. Full PG [47423029673 / 145356244688](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244688) attempt 1: 1690 tests, 1653 passed, 37 skipped, no failures/errors; 147/147 QrWarehouseHandoverQualificationTest. Runner verifies six specific cases including readyPickerOffboardingAndRehireUseNativeHttp, returnQuarantineRestockUsesNativeHttp, allNativeRoutesMatchFrozenSecurityInventoryAndCommerceOpenApi, everyNativeRouteRejectsInvalidAdmissionWithStableProblems, exportCompleteNativeOpenApiStructuralContract, commercialConflictsAreStableSafeProblems; reviewed 15/15 routes. Migration [47423029673 / 145356243924](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356243924) attempt 1: seed 1/1, upgrade 1/1; historical fingerprints retained, 128 stripes, key backfill and immutable trigger verified. [artifact 15889213366](https://github.com/alimbetov/RM/actions/runs/47423029673/artifacts/15889213366) SHA-256 `21a24a7e15c20452a95a01ee1136017cfa028493eab2fa0c51f01ef8eb311907`; [artifact 15891157264](https://github.com/alimbetov/RM/actions/runs/47423029673/artifacts/15891157264) SHA-256 `abaf1f1af67ffe12c056b625e74a8e1690fdb34f18669d6ca1613d2c7298e881`; [artifact 15890232042](https://github.com/alimbetov/RM/actions/runs/47423029673/artifacts/15890232042) SHA-256 `c98b338cd00f7650aceb5727d5ec0de6702cf1329c89f95f07bf8968fa8a2e13`. Artifact metadata/runner log digests verified, not independently downloaded/unzipped.

Reviewed controller-to-owner paths and specific executed test bodies; scoped acceptance for these seven commands only:

| Operation | Owner/HTTP evidence |
|---|---|
| `POST /api/v1/buyer/orders/by-qr/{publicRef}/returns` | CORE-RET-01: HTTP create, exact replay, changed quantity 409, independent no-effect; qr07R0ReturnPartialReplayAndOverReturnProtectsReceipt; qr07R0RejectsUncompletedOrForeignBuyerBeforeAnyReturnWrite; qr07R0ConcurrentPartialClaimsCannotExceedFulfilledQuantity; qr07R0CrossOrderDifferentBuyersSameKeyOneWinner |
| `POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/review` | CORE-RET-02: HTTP successful review; qr07R1ReviewApproveAndImmutableDecisionReplay; qr07R1FailsClosedWithoutGrantOrForCrossTenantReviewer; qr07R1RejectsStalePolicyWrongVersionAndIllegalTransition; qr07R1DecisionEventsRejectSqlTamperingAndConflictingReplays |
| `POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/approve` | CORE-RET-02: HTTP approved state; qr07R1ReviewApproveAndImmutableDecisionReplay; qr07R1RejectsStalePolicyWrongVersionAndIllegalTransition; qr07R1ConcurrentApproveAndRejectCommitExactlyOneDecision; qr07R1RevokedReviewerGrantImmediatelyDeniesFurtherTransitions |
| `POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/reject` | CORE-RET-02: HTTP reject, buyer denial, stale 409, exact replay and released capacity; qr07R1RejectReleasesAllocatedPartialReturnCapacity; qr07R1ConcurrentApproveAndRejectCommitExactlyOneDecision |
| `POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/receive` | CORE-RET-02/03: HTTP rotation denial, revoked warehouse admission, insertion rollback and exact replay; qr07R2DeniedScopesAndPrematurePostingHaveNoSideEffects; qr07R2ConcurrentScansCanCreateOnlyOnePhysicalReception; qr07R2ReceptionHardCrashBeforeCommit; qr07R2ReceptionHardCrashAfterCommit; qr07R25ProofRejectsForgeryAndRotationAndConsumesOnce |
| `POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/post` | CORE-RET-03/05: HTTP RESTOCK and QUARANTINE, changed version 409, insertion rollback, replay and one stock credit; qr07R2RestockPostsOneLinkedStockMovementOnlyAfterInspection; qr07R2WriteOffAndQuarantineNeverIncreaseSellableStock; qr07R2JvmHardCrashBeforePostCommitRollsBackAndRetryPostsOnce; qr07R2JvmHardCrashAfterPostCommitReplaysOriginalMovement; qr07R2TwoIndependentJvmsCannotDoubleRestockOneReturn; qr07R25ConcurrentReturnPostingAndWarehouseRevocationIsAtomic |
| `POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/quarantine/resolve` | CORE-RET-04: HTTP RESTOCK/DISPOSE, denied actor, exact replay and changed action 409, stock and immutable financial oracle; RET04-D/E3A/E3B/E6C exact-SHA evidence 56/56; qr07R25QuarantineResolutionTenantAndWarehouseScopeCannotCross |

Seven of 15 operations AUDITED, no complete controller: Buyer 1/4, Seller 3/5, Warehouse 3/6. Remaining: six read routes (existing positive/negative HTTP and shared projection executed; explicit same-tenant role/warehouse and cross-tenant filter/paging no-effect reconciliation); buyer proof issue (rotation/recovery/history positive but explicit buyer denial before issuance to reconcile); inspect (positive changed-version conflict and stock invariants executed; exact original-version replay and route-specific grants remain to map). No claim of new product defect solely from evidence gap. UAT_1 physical scope only, no refunds/cancellation expansion. Production HOLD; final release distinct from bounded operation acceptance.

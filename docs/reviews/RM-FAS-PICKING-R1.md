# RM-FAS-PICKING-R1 — bounded source review and recovery read fence

Parent reviewed SHA: 08b3dda39e3edc2a514bcd7ad69322b575b53176. Scope: existing PickingController (5 routes) and PickingRecoveryController (6 routes), plus their owner service and linked QR/Handover, IAM and inventory journeys. No new routes, schema or MVP capabilities. Queue/responsibility and pickup recovery adapters remain separate adjacent audit scope; no claim of module closure. Canonical acceptance is exclusively RM-FAS-AUDIT-REGISTER.md.

## FE-PICK-001 — current incident warehouse isolation

Before repair, getOpenException verified an actor's warehouse grant but checked order warehouse only when an open incident existed. A staff member scoped to a second warehouse could distinguish a known order without an incident (null, HTTP 404) from a missing order (ORDER_NOT_ACCESSIBLE). Candidate repair binds the order to its reservation warehouse before reading any incident, prioritizes active reservations and denies mixed active warehouses. Historical reservation association is retained when no active reservation exists, to avoid breaking terminal reads on the original warehouse. Orders without reservation association fail closed. No stock or order mutation.

Candidate regression: QrWarehouseHandoverQualificationTest.fasPickingCurrentIncidentRequiresOrderWarehouseEvenWhenEmpty verifies a genuinely assigned second warehouse, known and missing order denial, authorized empty/open reads, unchanged row version and stock. Test is saved, not executed in this turn. Terminal/history semantics and native HTTP mapping still require named runtime cases.

## Route disposition (source reviewed; no AUDITED promotion)

Base: /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking

| Controller | Route | Disposition |
| --- | --- | --- |
| PickingController | GET base | SOURCE_REVIEWED |
| PickingController | PUT /assignee | SOURCE_REVIEWED |
| PickingController | POST /start | SOURCE_REVIEWED |
| PickingController | POST /lines/{lineId}/confirm | SOURCE_REVIEWED |
| PickingController | POST /ready | SOURCE_REVIEWED |
| PickingRecoveryController | GET /exceptions/current | NEEDS_REWORK — candidate saved |
| PickingRecoveryController | POST /exceptions | SOURCE_REVIEWED |
| PickingRecoveryController | POST /exceptions/{incidentId}/resolve-physical | SOURCE_REVIEWED |
| PickingRecoveryController | POST /exceptions/{incidentId}/repack/{lineId} | SOURCE_REVIEWED |
| PickingRecoveryController | POST /exceptions/{incidentId}/restart | SOURCE_REVIEWED |
| PickingRecoveryController | POST /exceptions/{incidentId}/decline-buyer-change | SOURCE_REVIEWED |

## Candidate owner evidence (execution not yet accepted)

QrWarehouseHandoverQualificationTest: qr05PreparingAndReadyRequireFullPickWithoutDebitingStock; qr05WrongWarehouseAndRevokedAssignmentBlockPreparation; xdPickingAssignmentHandoffPreservesPicksAndFencesFormerAssignee; xdPickingRepackRequiresAllPhysicalReturnsAndFreshGeneration; xdPreparationPhysicalIncidentHoldsReadyAndRequiresExactRecheck; xdPreparationBuyerChangeAndReverseShortageKeepOriginalSnapshotAndReserves; xdPreparationMissingItemAndInterruptedWorkCannotAdvanceUntilReviewed; final2PostgresCrossOrderPreparationReceiptCollisionRollsBackLoser; xdNoShowPostgresqlHardCrashBeforeAndAfterCommitIndependentJvmReplay. IamNativeHttpQualificationTest: readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp. Method presence is not proof. Map each route to exact BSR IDs and accepted HTTP and independent PostgreSQL oracle, then retain run/job/attempt and artifact SHA-256. Review denial, replay, stale CAS, wrong warehouse/tenant, membership revocation, generation restart and no premature stock movement. Reconcile adjacent queue and recovery adapters and OpenAPI. No execution counts claimed, no production admission.

Conclusion: NEEDS_REWORK / QUALIFICATION_PENDING. 11 scoped routes reviewed; 0 newly accepted AUDITED. Frontend module closure not established.

## R1.2 — native recovery candidate

Parent 39650ae5a748c67355b31a715708b06738298cf6. Historical repair 4b19dd350d5e62ca04c42d35ebb6e7416bb40d96: 19 queued / 7 cancelled workflows at inspection, including exact-SHA 47377133388 and domain PG 47377133152 cancelled. No accepted execution. Existing readyPickerOffboardingAndRehireUseNativeHttp now invokes fasPickingRecoveryHttp: all six recovery operations, dual-granted warehouse denial, damage/recheck, hold blocks proof, interrupted repack/restart, generation fence, buyer change decline, same-key replay, independent balances/reserves/movement/confirmation counts. Existing reverse/buyer-change journeys retained. R1.2C still requires operation-specific concurrent confirmation and assignment evidence; R1.2F queue/terminal read open; R1.2Q exact BSR/OpenAPI mapping and artifact admission pending. No new routes, DDL or production changes. 0 new AUDITED.

## R1.3 — concurrent owner commands and terminal read candidates

Parent 2dcccde1338f2a28b8cbf564154f4fcbedcac1d9. R1.2 SHA faa769359e7e168a29cfa74c253342df518a266f at inspection: 19 queued / 7 cancelled; exact-SHA 47377780058 and domain PG 47377780123 cancelled. No evidence accepted. Added five named owner tests: fasPickingPgConcurrentConfirmationAndReplay (same/distinct keys); fasPickingPgConfirmationVersusAssignmentBothCommitOrders; fasPickingPgIncidentOpenAndResolveContention; fasPickingQueuePagesScopeAndTerminalExclusion; fasPickingTerminalIncidentReadKeepsWarehouseFence. PostgreSQL race helper proves actual blocking via pg_blocking_pids; three tests require PG and skip on H2. Queue covers two active orders, placed and completed exclusion, bounds, warehouse and tenant scope; terminal checks completed/cancelled historical reservation and no effects. Existing PickingQueueController and PickingResponsibilityController each add one route to broader Picking denominator (13 total); HTTP queue/terminal and responsibility pagination still require explicit evidence. No production changes or new scope. No BSR/OpenAPI acceptance, no test execution claimed. 0 newly AUDITED.

## FINAL-Q — HTTP read boundaries and reviewed contract candidate

Reviewed parent 087e8026601b441f4a4393a9a2e60144502717e2. CI inspection: R1.2 faa76935 19 queued / 7 cancelled; R1.3 afc1a842 18 queued / 7 cancelled; role-fixture correction edcc6424 19 queued / 7 cancelled. No accepted executed cases; exact-SHA runs 47377780058, 47378137468, 47378219718 cancelled. No gates modified.

Existing Native HTTP offboarding journeys now assert queue first/empty page, bounds, tenant/warehouse/buyer denial, responsibility pagination and denial before recovery, terminal incident reads and queue/responsibility exclusion after COMPLETED/CANCELLED. Independent business snapshot on PostgreSQL; original service multi-row queue tests retained. Added standalone docs/api/rm-native-picking-v1.openapi.json for all 13 existing routes and fasPickingOpenApiMatchesNativeHandlers for method/path, body field, query parameter and unique operation ID parity. Existing security allowlist and structural export retained. No new API or DDL.

Canonical BSR candidate mapping (RM-SFC-PICKING-R1.md): CORE-PICK-01 -> qr05PreparingAndReadyRequireFullPickWithoutDebitingStock, R1.3 confirmation/assignment tests and native ready/repack generation journey; CORE-PICK-02 -> qr06CredentialRequiresVerifiedBuyerAndReadyState and native preview/expiry/denial; CORE-PICK-03 -> qr06ReissueInvalidatesOldSecretAndExpiredProofNeverDebits and native proof reissue; CORE-PICK-04 -> qr06PostgresConcurrentScansWithDifferentKeysFulfillOnlyOnce, QR06B race and independent JVM cases; CORE-PICK-05 -> qr06bPgJVMKilledBeforeCommitRollsBackAndRetrySucceeds / qr06bPgJVMKilledAfterCommitReplayHasNoSecondDebit and receipt/credential rollback cases. CORE-SAL-09 is a cross-domain proof fence; existing generic fulfill vs secure pickup qualification must be admitted separately, not inferred from these tests. Recovery, queue and responsibility are existing approved extension candidates; no new CORE IDs. No semantic BSR admission or evidence promotion claimed. FINAL-Q.1/.6/.7 remain pending executed exact-SHA evidence and artifacts; source candidate 13/13, new AUDITED 0/13.

## FINAL-RQ.1 — integration recovery

Reapplied only four reviewed insertion hunks from candidate dde47e84feda57127bf8e448e05d0c4f0ef2d4e3 to current parent 9f91449eb7c57ed610637dcb98b2ee26cdf0300e; no unrelated source or register rows replaced. Exact-SHA runtime admission remains required.

## FINAL.06T–06W-RQ.5B–5D

See [Sales report](RM-FAS-SALES-R1.md#final06t06w-rq5b5d--physical-command-and-strict-warehouse-race-candidate). New candidate Pick x Cancel and generic fulfill x proof races use actual verified checkout and persisted physical/stock oracles; retain existing Pick x warehouse scope and handover revoke evidence. No new endpoints or qualification promotion; actual successor PG and strict admission required.

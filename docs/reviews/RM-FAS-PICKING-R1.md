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

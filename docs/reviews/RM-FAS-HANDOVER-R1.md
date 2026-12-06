# RM-FAS-HANDOVER-R1 — physical pickup qualification

Status: PARTIAL / QUALIFICATION_PENDING — two bounded Native operations and PickupHandoverController accepted at 6f3e5939; six adjacent operations open. No production admission.
Initial reviewed SHA: 9961ece31c9d125d47c637784852cfd979acaa22.
HTTP test candidate: 42092791b931e1c69fb78c7f4bbc40b45187b2c2.
Scope: approved MVP, existing native routes; no new business policy or production code.

## Operation evidence inventory

| Operation | Source reviewed | Authored or existing tests | Disposition |
|---|---|---|---|
| POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview | PickupHandoverController, SalesPickupHandoverService.preview | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp (new success/repeat, safe projection, current version, no-store, malformed body, warehouse/tenant and rehired-actor denial, no-effect assertions); reversePickerOffboardingAndRehireUseNativeHttp; QrWarehouseHandoverQualificationTest.bsrPick02IssuedProofPreviewAndDenialsHaveZeroCommercialEffectsPg | QUALIFICATION_PENDING |
| POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete | PickupHandoverController, SalesPickupHandoverService.complete | same HTTP journeys: explicitConfirm=false, stale version, exact full receipt replay, new-key conflict, consumed proof denial and SQL snapshots; existing qr06* and qr06bPg* service tests | QUALIFICATION_PENDING |

BuyerPickupController and PickupRecoveryController are adjacent boundaries, not accepted by this audit. Buyer issue is one-time raw secret delivery, not replay of the secret; recover via a fresh generation per existing policy. Ten-minute TTL remains UAT-only.

## Source observations

- Preview checks fresh read permissions, tenant/warehouse proof binding, order and credential row locks, current database expiry, active warehouse assignment and complete physical preparation; no intended business mutation.
- Complete checks SALES_ORDER_FULFILL and INVENTORY_FULFILL, warehouse scope and exact request fingerprint before replay. New completion validates READY_FOR_PICKUP and version; all inventory fulfillment, order status event, canonical fact, immutable receipt and credential consumption occur inside the transaction. An exact previously committed replay is evaluated before proof expiry/state; it still requires current admission.
- Service test sources already include single durable debit, different-key races, revocation in both orders, last-line/receipt/consumption failure rollback, independent JVM crash before/after COMMIT, two JVM contention and mixed/load profiles. Existence of tests is not execution evidence.

## Remaining admission

1. Verify exact-SHA HTTP test results (including both ready and reverse employee journeys) and actual named non-skipped PostgreSQL suite cases; inspect CI artifact hashes and XML. Dedicated QR06B load and extended profiles need separate applicability/evidence checks.
2. Reconcile reviewed HTTP/OpenAPI contract, typed errors, no-store/security policy and SQL invariants; inspect expiry-boundary, changed fingerprint, current revoked admission, and cross-order collision coverage. Add narrowly targeted tests only where missing.
3. Review buyer proof and recovery boundaries separately before module-level closure. Import prior evidence only after source applicability and exact SHA verification.
4. Promote each operation, then controller, only after register requirements are satisfied. Production release gate remains independent.

No local compilation or execution was performed for the candidate; no AUDITED rows have been added.


## FINAL-Q — cross-domain qualification candidate

Source baseline: ce90ded6c1169862739ce7fb2429ee4e29e499c7. HTTP candidates: 7e0cdbe759ac23dadd1d01c6ad53a1003125c4ab and 50703e4f153d97d87475dad761cc8c984565505c.
All eight native routes exist in src/test/resources/contracts/native-v1.routes as SESSION. Static reviewed commerce OpenAPI does not include these eight paths; existing runtime exporter and HTTP-C1 specification are not a substitute for reviewed DTO/error semantics. Q.6 remains pending.

| Controller / route suffix | Candidate coverage | Status |
|---|---|---|
| PickupHandoverController /preview | success, safe projection, repeated read, invalid, revoked/expired proof, scope denial | SAVED, execution pending |
| PickupHandoverController /complete | explicit confirmation, version, expiry, single durable handover, canonical replay and conflict | SAVED, execution pending |
| BuyerPickupController /pickup-proof | non-buyer denial, first issue, same key 409 without secret, distinct key generation 2, expired proof denial, revoked proof denial | SAVED, execution pending |
| BuyerPickupController /request-change | non-buyer denial, ready order buyer request, exact replay, proof issuance blocked during incident | SAVED, execution pending |
| PickupRecoveryController /no-show | existing no-show journey, premature complete denied, revoke proof | candidate pending |
| PickupRecoveryController /buyer-change | new buyerChangeReversePickerOffboardingAndRehireUseNativeHttp; approve existing request, exact replay, reverse lifecycle | SAVED, execution pending |
| PickupRecoveryController /lines/{lineId}/reverse | rehired actor denied, wrong physical quantity denied, valid and exact replay, reserves remain active | SAVED, execution pending |
| PickupRecoveryController /complete | incomplete denial, valid cancellation, replay, no handover, final unchanged on-hand and released reserve | candidate pending |

Q.5 existing readyPickerOffboardingAndRehireUseNativeHttp also traverses physical return through actual native HTTP. No new returns policy. Historical B2 document records 35/35 tests on be1fd8a1658296b559303de243243cf78e99c9a9 (run 45034966282); historical B3.5 review explicitly does not establish a sustainable throughput ceiling. Historical evidence must not be imported as current exact-SHA admission.
CI at inspection: 42092791 Domain PG and Exact-SHA cancelled; bbd466fb Domain PG and Exact-SHA cancelled; ce90ded6 25 queued. No new candidate executed locally. No AUDITED promotion.
Remaining: obtain exact-SHA non-skipped reports for all three HTTP journeys and applicable real PG concurrency/rollback cases, confirm error contracts and reviewed OpenAPI, inspect source applicability, reconcile actual artifact hashes and canonical register. Do not infer production or module closure. Fixture expiry uses persisted timestamp aging; no production TTL/policy change, no natural boundary race proof. 

## FINAL-Q actual evidence acceptance — GAZ-01 / 6f3e5939

Accepted evidence SHA: `6f3e5939ce139167a28582ea7f482af846c8da39`. [Domain PG 47554274051 / 145780803891 attempt 1](https://github.com/alimbetov/RM/actions/runs/47554274051/job/145780803891); [QR07 full 47554273967 / 145780803190 attempt 1](https://github.com/alimbetov/RM/actions/runs/47554273967/job/145780803190); [Exact-SHA 47554273896 / 145780803257 attempt 1](https://github.com/alimbetov/RM/actions/runs/47554273896/job/145780803257). All 26 push workflows SUCCESS. Exact-SHA Python 260/260, QA01B PASS, no evidenceErrors, development PASS, business and production HOLD. Independently downloaded three ZIPs and recalculated SHA-256 matching GitHub metadata: [PG 15948217227](https://github.com/alimbetov/RM/actions/runs/47554274051/artifacts/15948217227) SHA-256 `862e2a8832e8453834be3f0b2545148e8c0344dcfd0c437dc1aa561cdab78664`; [QR07 full 15948530811](https://github.com/alimbetov/RM/actions/runs/47554273967/artifacts/15948530811) SHA-256 `ec79caacf513b7b273887c1c48bbd3e57e754672c4c1c6ca4cc63fafe7d4954e`; [manifest 15948575726](https://github.com/alimbetov/RM/actions/runs/47554273896/artifacts/15948575726) SHA-256 `f33de0a9d53b7606f02af9322783f458ee804c317f3e0cf3ec229a5b1649f6ff`.

Domain PG 1690 total, 1653 passed, 37 skipped, 0 failures/errors. Native HTTP XML 45 total, 43 passed; only r08NativeGalleryAndScannerHttp and avatarFinalPopulatedHttpSqlBudgetAndBinaryUpload skipped. QrWarehouseHandoverQualificationTest 147/147 passed. Raw XML SHA-256 Native HTTP `174ca8bc4b237008026664a9437e8c0562fe40ced025d2f417928351431af356`, QR suite `06c0a739b929ad3271d0c967d830a45ec94fe3c7e86c71c4b01a41fc09b52249`. Required methods read from actual XML, not inferred from counts. QR07 full archive exact-sha.txt matches; runtime OpenAPI SHA-256 `f8209d197dafa3680139bfd830da06c49128c8e2358d514748e69945ca00fa9e`: all 8 Handover operations REVIEWED_DOCUMENT / SESSION, generated exporter explicitly checks DTO/transport parity for all three controllers, executed method PASS.

| Operation | Actual evidence and disposition |
|---|---|
| preview | AUDITED — bounded existing Native UAT route. readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; buyerChangeReversePickerOffboardingAndRehireUseNativeHttp; allNativeRoutesMatchFrozenSecurityInventoryAndCommerceOpenApi; exportCompleteNativeOpenApiStructuralContract; bsrPick02IssuedProofPreviewAndDenialsHaveZeroCommercialEffectsPg; qr06CredentialRequiresVerifiedBuyerAndReadyState; qr06PreviewDoesNotConsumeAndCompletedHandoverDebitsOnce; qr06ReissueInvalidatesOldSecretAndExpiredProofNeverDebits; qr06ForeignWarehouseAndSuspendedStaffCannotUseProof. Source assertions: safe projection, no-store, repeat equality, expired/revoked/consumed proof, wrong tenant/warehouse, rehired denial, invalid body and unchanged owner snapshot. |
| complete | AUDITED — bounded existing Native UAT route. readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; buyerChangeReversePickerOffboardingAndRehireUseNativeHttp; allNativeRoutesMatchFrozenSecurityInventoryAndCommerceOpenApi; exportCompleteNativeOpenApiStructuralContract; qr06PostgresConcurrentScansWithDifferentKeysFulfillOnlyOnce; qr06PostgresLastMovementFailureRollsBackEveryLineAndProof; qr06PostgresImmutableHandoverReceiptsRejectTampering; qr06bPgAmbiguousResponseReplayCannotDuplicateInventory; qr06bPgJVMKilledBeforeCommitRollsBackAndRetrySucceeds; qr06bPgJVMKilledAfterCommitReplayHasNoSecondDebit; qr06bPgTwoIndependentJVMsCompeteForOneHandover; qr06bPgReceiptInsertFailureRollsBackAllEffectsThenRetrySucceeds; qr06bPgCredentialConsumptionFailureRollsBackReceiptAndInventory; final2PostgresCrossOrderHandoverCollisionRollsBackInventoryAndProof; p1PostgresHandoverSalesAndInventoryAppendFailureRollsBackBothDomains; both scope/role/account revocation commit orders in qr06bPg. Source assertions: explicit confirmation, stale version, valid completion, exact full response replay, fresh-key conflict, denied admission, one receipt, stock conservation/linked debit and unchanged financial snapshot. |
| pickup-proof | Named HTTP and service cases executed; issue/reissue, same-key secret recovery denial, expiry and revoked proof. Remaining route-specific current buyer/tenant admission, race and discovery/recovery matrix reconciliation before promotion. |
| request-change | Named buyer-change HTTP passed; owner denial, replay and blocked proof. Remaining scoped negative and owner transition matrix reconciliation. |
| no-show | Named reverse HTTP passed; start/replay, premature complete, handover denial. Remaining route-specific RBAC/tenant/warehouse matrix review. |
| buyer-change | Named buyer-change HTTP passed; start/replay, incident and proof fence. Remaining direct scope and invalid-incident matrix review. |
| reverse line | Both reverse HTTP passed; rehired denial, wrong quantity, replay, reserves retained. Remaining cross-tenant/warehouse and changed-key/fingerprint route review. |
| recovery complete | Both reverse HTTP passed; premature denial, final cancellation/replay, no handover, reserve release and unchanged commercial snapshot. Remaining scoped negative and recovery matrix review. |

PickupHandoverController 2/2 accepted for bounded Native UAT contract; no broad CORE-PICK semantic promotion, natural expiry boundary or production throughput claim. BuyerPickupController 0/2 and PickupRecoveryController 0/4 accepted, not missing implementations. Module 2/8 operations and 1/3 controllers accepted. Remaining six operations, discovery/reopen and end-to-end BSR variant evidence remain open. Keep historical evidence and requalify current HEAD after any changes; no local Java rerun. Exact-SHA manifest W6 still 56 semantic gaps, no missing mapped executions, 0/54 CORE exact semantic admissions plus 0/2 addenda; do not equate operation acceptance with complete BSR qualification. Next: review six remaining routes against existing named HTTP/service tests, add only demonstrated missing variants.

## GAZ-01-HQ — direct HTTP scope and reverse reopen candidate

GAZ-01-HQ candidate on parent `a7612ae1fc75ab9fbd1e91ba71d68a2fe24575b4`: prior 24/24 workflows SUCCESS, QA01B PASS, errors [], 5704 aggregate records/733 skipped, Business/Production HOLD ([Exact-SHA](https://github.com/alimbetov/RM/actions/runs/47557699756/job/145791702673)). Reused ready/reverse/buyer-change Native HTTP journeys. Added actual order QR rotation and denial of retired reference on proof and change, non-owner buyer denial, missing buyer-change incident, stale versions, same-key changed fingerprint, direct buyer/foreign tenant/warehouse recovery start denial, reverse line cross-scope and reopen (work.rowVersion, reversePicked), complete wrong scope and denied replay, cancelled buyer order reopen; independent persisted no-effect snapshots. Existing Picking Progress GET is sufficient for known line state and order version during reverse recovery, no new endpoint. Existing service evidence includes cross-order proof collision, both issue/recovery commit orders, distinct employees reverse contention, release rollback and independent JVM replay. Added three named Native HTTP methods to mandatory current PostgreSQL exact-SHA case set. No new product behavior, roles, API or DDL. Historical preview/complete acceptance remains scoped to 6f3e5939; shared test changes require current requalification. Six adjacent operations remain QUALIFICATION_PENDING; active account lifecycle variations and full discovery/role matrix remain to reconcile. No local Java execution; source candidate only until actual CI XML and gate acceptance.

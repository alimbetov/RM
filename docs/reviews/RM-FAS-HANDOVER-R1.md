# RM-FAS-HANDOVER-R1 — physical pickup qualification

Status: SOURCE_REVIEW / QUALIFICATION_PENDING. No production admission.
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

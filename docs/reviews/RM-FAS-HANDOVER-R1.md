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

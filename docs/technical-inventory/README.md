# RM Technical Inventory — R0 / R1A–C.1

Specification: [RM-TECHNICAL-INVENTORY-R1-TZ](../spec/RM-TECHNICAL-INVENTORY-R1-TZ.md). This implementation is a static candidate, not new FAS/BSR or release gate.

## Reproduce locally
Requires Git and Node.js 20+ (stdlib only; optional developer tooling, no runtime or CI dependency added).
```bash
node scripts/qualification/rm_inventory.mjs collect --ref HEAD > /tmp/rm-inventory.json
node scripts/qualification/rm_inventory.mjs validate --snapshot /tmp/rm-inventory.json
node scripts/qualification/rm_inventory.mjs report --domain IAM
node --test scripts/qualification/test_rm_inventory.mjs
```
Collect uses pinned Git blobs rather than dirty worktree; it joins frozen inventories with the existing historical R3 matrix, current controller fingerprints, authored OpenAPI schemas and explicit method-specific source matchers. It never treats source matcher existence as effective filter-chain order or owner RBAC proof. Runtime/profile validation remains in the existing Spring exporter. Authored JSON schemas (including nested refs and inline request/response bodies) are not actual Java/Jackson wire proof. Unknown/mismatched entries remain findings; UI disabled. No FAS or gate changes.

Initial execution at c524b5977d27528ba82ed1812b705c315b2d5ada: {"controllers":73,"active":378,"native":361,"nonNative":17,"staged":13,"bindings":391,"fasHistorical":106,"unchangedControllerBindings":391,"authoredDocumentsScanned":3,"authoredDocumentsExpected":21,"authoredRoutesScanned":72,"authoredSchemas":54,"authoredFields":225,"sourceMatcherFound":386,"ownerPolicyQualified":0,"uiQualified":0,"pendingRoutes":0,"findings":0}. Connector execution loaded three IAM authored documents only; the full local collector reads all 21 active/staged documents. See checkpoint. Controller fingerprints are compared to historical matrix HEAD; route changes require actual runtime mapping regeneration, not automatic historical rebinding. Non-Native commercial fallback requires chain review. Node selected because pure collector logic was executable in the connector environment and can be reused by the planned frontend; no package installation or CI change. Python CLI in spec was proposed, not normative. Full Node CLI and test suite require actual local/CI execution.

Next: full collector and independent negative tests; real profile-aware MVC/Jackson export, Java DTO recursive closure, effective security chain/owner predicate review and business traceability. Continue existing GAZ/Exact-SHA independently.

## R1A–C.2 full authored snapshot

All 21 active/staged authored contracts processed at f02cc120c17ff4713fa04f154c7b68f879a6de05, 391 operations, 294 schema definitions, 1410 direct property occurrences, zero structural findings from the implemented comparisons. Full in-process collector executed twice with identical output. Three regression cases and five negative snapshot mutations exercised in connector JavaScript; this does not replace Node CLI/node:test or Spring qualification. [Compact index](snapshots/full-static-index.json), [checkpoint](checkpoints/INV-R1A-C.2.json), [OIDC fallback review](review/iam/oidc-commercial-fallback.json). The compact index omits duplicate full operation payloads; authored JSON pointers and recursive schema refs are retained. Initial partial index remains historical.

Reproduce the full compact index (requires Git history including the historical matrix baseline):
```bash
node scripts/qualification/rm_inventory.mjs collect --ref f02cc120c17ff4713fa04f154c7b68f879a6de05 --compact > /tmp/rm-inventory-full.json
node scripts/qualification/rm_inventory.mjs validate --snapshot /tmp/rm-inventory-full.json
```
Validation now rejects incomplete scans and unexpected admission claims. JSON Schema v1 is a structural contract candidate; direct JS checks additionally enforce coverage and refs. The validator intentionally rejects the initial partial snapshot. Full runtime profile, recursive Java DTO and owner RBAC proof remain OPEN. Feature Freeze ACTIVE; FAS 106 unchanged.

## INV-R1A.3 / R2A source slice

[Checkpoint](checkpoints/INV-R1A.3-R2A.1.json), [adapter review](review/iam/iam-organization-adapters.json), [partial owner policy review](review/iam/iam-organization-owner-policy.json), [BSR candidate crosswalk](review/iam/iam-organization-bsr-candidates.json). Runtime exporter is test-only and wired into three existing qualification tests; actual Maven execution remains pending. See [report](../reviews/RM-GAZ-TECHNICAL-INVENTORY-R1A.3-R2A.1.md).

## INV-R1C.4B / R2B — expanded domain inventory

[186-operation adapter index](snapshots/domain-adapter-index-r2b.json), [Catalog/Storefront/CRM adapters](review/commerce/catalog-storefront-crm-adapters.json), [45 partial IAM/ORG owner reviews](review/iam/iam-organization-owner-policy-r1c4b.json), [BSR candidate crosswalk](review/commerce/r2b-bsr-candidates.json), [checkpoint](checkpoints/INV-R1C.4B-R2B.json). Source-level only; no FAS promotion.

Runtime reconciliation (once actual exported files exist):
```bash
node scripts/qualification/rm_inventory.mjs collect --ref <actual-export-SHA> --compact > /tmp/rm-current.json
node scripts/qualification/rm_inventory_runtime.mjs /tmp/rm-current.json target/qr07-full-pg/native-openapi/technical-inventory.json target/rm-technical-inventory/native-report-management.json target/rm-technical-inventory/oidc-commercial.json
node --test scripts/qualification/test_rm_inventory_runtime.mjs
```
The verifier checks exact route sets for observed qualification flags, matching handlers, SHA, graph roots, chain indexes, and profile union. It does not verify artifact origin or claim actual execution/authorization. Additional profile export and CI artifact publication remain open. Reuse existing tests and exact-SHA admission, no new gate.

## INV-R1C.5A–B — full IAM/ORG owner-method source coverage

[20 auth/profile/access reviews](review/iam/iam-organization-owner-policy-r1c5a.json) and [22 lifecycle reviews](review/iam/iam-organization-owner-policy-r1c5b.json), based on source SHA 260e0ae633b45f1b8149cfb3592f647470360f65. The union with the 45-operation R1C.4B review was checked against all 87 IAM/ORG adapter keys in connector JavaScript: 87 unique, no missing or new keys. The original 15 are already included in R1C.4B; do not double-count.

This closes **method-level source coverage only**, not transitive effective security, actual Spring runtime, DTO parity, BSR semantics or FAS. The 25 push workflows at the source SHA were queued when inspected; no fresh artifacts accepted. Source-only changes, no Java or release gate change. Canonical FAS remains 106 per previous checkpoint; UI actions remain disabled; Feature Freeze ACTIVE, production HOLD.

Next: R1A.3-RQ / R1A.4 actual runtime artifact and remaining profile qualification; R2B.4A–B owner semantics for Catalog/Storefront (38) and CRM (61); R2C controller adapters 186 → 391; R3.1 cross-domain impact graph. Source and runtime denominators remain independent.

## INV-R2B.4 / R2C / R3.1 — full adapter source inventory and advisory impact graph

- [Catalog/Storefront owner review: 38](review/commerce/catalog-storefront-owner-policy-r2b4a.json), [CRM owner review: 61](review/commerce/crm-owner-policy-r2b4b.json). Together with IAM/ORG: 186/391 partial owner-method reviews, 205 outstanding.
- [Sales/Inventory 56](review/global/sales-inventory-adapters-r2c1a.json) + [41](review/global/sales-inventory-adapters-r2c1b.json), [Tasks/Files 56](review/global/tasks-files-adapters-r2c2.json), [residual domains 52](review/global/residual-adapters-r2c3.json). Together with prior slices: 391 unique operations / 73 controllers; 389 with direct injected call hints, 356 with historical action candidates, 175 with BSR candidates.
- [Global impact index](snapshots/global-impact-index-r3.1.json): 2,218 dependency keys / 5,516 edges. The union was checked against the static 391-operation denominator, unique operation IDs and reverse edge referential integrity. Historical FAS links: 106, unchanged. Owner permission mentions inside narrative or conditional predicates are not complete machine-readable permission edges.
- [Runtime profile plan](checkpoints/runtime-profile-plan-r1a4.json): three existing wired contexts predict 374 unique routes; eight planned/wired contexts predict 391. Five remaining contexts are not wired. Actual Spring route union, artifact provenance, DTO parity and runtime acceptance remain open. At inspection of source SHA 83fc6dd1e4ca15cec998e468ce707de1e77c535e, 7 workflows completed as cancelled and 18 queued; no runtime artifact found in the two inspected runs (48791499693, 48791499736). Do not reuse that CI state for successor SHA.

Advisory query:
```sh
node scripts/qualification/rm_inventory_impact.mjs validate docs/technical-inventory/snapshots/global-impact-index-r3.1.json
node scripts/qualification/rm_inventory_impact.mjs impact docs/technical-inventory/snapshots/global-impact-index-r3.1.json 'directCallHint:NativeSessionService#withActor' 'bsrCandidate:BSR-FILES-01'
```
The exact query union (306 operation IDs), unresolved-key handling and dangling-edge rejection were executed in connector JavaScript using the committed graph data and pure function bodies. Node CLI execution remains pending. An unresolved key returns exit code 2; no result authorizes skipping CI. The graph is advisory and not a resolved transitive Java call graph, transaction map or effective authorization decision.

Feature Freeze ACTIVE; production HOLD; FAS 106 unchanged; UI actions disabled. Next: actual runtime artifact recovery and remaining profile wiring, owner predicate review for 205 residual operations, transitive graph and conditional permission extraction, DTO/Jackson/OpenAPI/TS parity and BSR semantic disposition.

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

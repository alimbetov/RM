# RM-MVP-ONBOARD-R1D-FINAL — Integrated Service & FAS Qualification

Date: 2026-12-04. Reviewed source: `a5f7676ccedfa6e6653026b6c354c7d76cd20dfe`. Branch: base_dev.
Disposition: QUALIFICATION_PENDING / ACTIVATION HOLD. This is a source/evidence checkpoint, not a qualification result.

## Scope and governing gates

Parent [ONBOARD-01](../spec/RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md), [R1U](../spec/RM-MVP-ONBOARD-R1U-UNIFIED-PRODUCT-XLSX-R1.md), [FAS](../spec/RM-FAS-ALL-R1.md) prevail. GATE-0 SERVICE_FUNCTIONAL_COMPLETE@SHA and R0 SELLER_EDIT_SECURITY_PASS must be admitted before extension activation. Existing development-only candidates are reviewed, not admitted. INITIAL_CREATE / RESULT-RETRY only; no new routes, new permission, additional BSR, or automatic publication. Remaining modes and CRM deferred per parent specification. Existing owner journeys remain in their canonical FAS modules. Direct HTTP denominator not established/approved for ONBOARD under G2; do not count candidate API descriptions as implemented routes.

## Actual evidence snapshot

[Seller Edit run 47401033767 / job 145279211872](https://github.com/alimbetov/RM/actions/runs/47401033767/job/145279211872) queued; no artifacts returned. 26 push workflows returned queued, including Exact-SHA run 47401033700 and Development Admission run 47401033503. No tests executed by this review; no current-SHA JUnit PASS, artifact checksums, or admission asserted. Historical seller-edit [diagnostic](RM-SELLER-EDIT-R0-DIAGNOSTIC-2026-11-24.md) remains the R0 source/evidence history.

| Increment | Source observation | Disposition / remaining acceptance |
|---|---|---|
| FINAL.1 | Maven clean test in seller-edit workflow | Await actual compilation/regression; correct actual failures |
| FINAL.2 | PostgreSQL 17; native actor, document/SKU, cancel/apply and independent JVM before/after commit/replay cases named | Verify exact suite identities, execution, no required skips, independent SQL oracles |
| FINAL.3 | 10/100/1000-row sequential measurements; R0 mixedRound covers prepared owner composition | F-ONB-001: no full 1000-row importer mixed workload demonstrated by inspected test; no SLA inferred. Verify contention with receipt/transfer/stocktake/reservation, commit orders and conservation; explicit invalid-last-row zero-effect proof |
| FINAL.4 | Real LibreOffice install and named roundtrip; scanner CLEAN/ERROR/INFECTED stub tests; ClamAvFileScanner has scanProductWorkbook implementation | F-ONB-002: seller workflow has no real clamd service; 1000-row fixture uses scan stub. Require actual workbook scan CLEAN, infected and unavailable denial via production adapter, bound hash and zero business effects; Excel compatibility not inferred from Calc |
| FINAL.5 | Named quota and receipt sealing/cleanup cases | Accept actual tests; verify fresh and populated upgrade, retention and replay after cleanup; no migration proof inferred |
| FINAL.6 | Named R1D candidate evidence checker | ONBOARD_SERVICE_QUALIFIED not admitted |
| FINAL.7 | Current service source candidates, owner authorization and workbook handling; no HTTP/G2 admission | FAS owner journey evidence mapping only under existing scope, extension qualification HOLD |
| FINAL.8 | Catalog, IAM, inventory, Files and storefront owners are existing dependencies | Reconcile actual owner invariants, stock/ledger/fact conservation and immutable financial/QR snapshots where applicable; no new domain |
| FINAL.9 | Canonical register consulted and dependency checkpoint recorded | No AUDITED promotion; retain current historical evidence |
| FINAL.10 | Exact-SHA and G0/R0 required; G2 separate | Activation HOLD; frontend NOT READY for extension |

The seller-edit workflow retains its existing 38-test evidence gate and separately names 11 native importer cases, 14 workbook cases and 3 scan cases. These are required case names, not test results; do not add denominators without deduplication. Review observed scan semaphore (two concurrent scans per JVM), snapshot cloning, CLEAN-only admission, hash of parsed bytes and finally-release. It is not a distributed tenant quota or real ClamAV proof. Candidate findings F-ONB-001/002 are evidence gaps, not proven runtime defects.

## Next action

Admit actual existing exact-SHA CI and G0/R0 evidence first, repair real regressions; then resolve F-ONB-001/002 and remaining retention/migration and owner journey evidence within approved scope. Do not add a new FAS denominator before G0, alter source BusinessApiAudit enum, invent HTTP routes, or claim frontend/production admission. Reconcile any new HEAD before accepting execution. This checkpoint changes documentation only; CI on a later SHA must be independently admitted.

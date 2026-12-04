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

## RQ.1–RQ.4 — Candidate evidence hardening (2026-12-04)

Reviewed HEAD `a7a7e2d764a3fc711c86362cc30dea735ebf683b`. Current push snapshot 21 queued / 3 pending; prior SHA seven cancelled, no actual regression stack or accepted XML. Seller Edit run 47401033767 remains queued. G0/R0 HOLD. Follow-up review found the already existing workbook live clamd test in RustFsRealClamAvE2ETest and pinned daemon infrastructure in rustfs-real-infra-e2e.yml: no duplicate daemon/workflow. F-ONB-002 is narrowed to actual evidence acceptance. Strengthened exact byte digest, context binding and named zero-skip live XML admission; existing standalone EICAR and unavailable negative cases retained. No DB effects assertion added for live scanner-only test; integrated denial remains to verify.

F-ONB-001: strengthened existing mandatory 1000-row method with invalid final physical row, no apply identifiers, unchanged owner footprint, then actual full-batch collision with a manual receipt on existing stock using an independently selected matching bucket and existing PostgreSQL wait-edge helper. Retain exact owner footprint and replay assertions, add manual ledger and stock oracles. This covers one forced manual-first receipt order only; full mixed transfer/reservation/stocktake, reverse order and sustained workload remain open. Timing is not SLA. No tests executed by this review; compilation and runtime are pending. No change to candidate services, routes, migration or production gates. RQ.5–7 unchanged; no FAS AUDITED promotion.

## RQ.8 — Remaining mixed workload & populated candidate compatibility (2026-12-04)

Reviewed HEAD `30dfcf294b75d1d304a85d7e4860275193c0f81c`; 26 current push workflows (25 queued, 1 pending). Seller Edit 47402585795, real ClamAV 47402585699, Exact-SHA 47402585313 and Development Admission 47402585438 queued; no accepted current XML. Two named mandatory cases added to existing seller workflow, prior names retained. RQ.8A/C: six 100-row import rounds in a single populated tenant; actual PostgreSQL wait-edge assertions for Transfer and Stocktake START in both orders; independent owner stock, ledger, fact/dimension and per-batch receipt replay checks. RQ.8B/C: two distinct real Native root transactions synchronized before commands for Reservation of a previously published item and Stocktake POST on a pre-existing position; no guaranteed wait edge or specific order claimed. New imported items remain DRAFT. RQ.8D: bounded repeated workload, 600 rows, not sustained throughput or SLA qualification; previous 1000-row manual receipt case remains required. RQ.8E: candidate SQL reapplication after existing owner records plus import/replay and unchanged prior fact; not a fresh production migration or historical Liquibase upgrade. Candidate DDL remains test-only and prior tests may already have created schema. No production changelog added before G0/R0. RQ.8F/H remain pending actual exact-SHA outputs. RQ.8G: canonical register checkpoint only; no AUDITED, G2 or activation. No compilation/runtime execution by this review. Required follow-up: actual regression correction, independent isolated populated upgrade when migration is authorized, sustained mix with defined SLA and actual evidence admission. No new feature or workflow.

## GREEN-BASELINE-RQ.2 — Actual execution on 58089cb0

Seller Edit run 47405228713 job 145294072689: 88/89, zero skips. Native owner 21/21 including 1000-row collision, repeated 6x100 import, populated candidate, JVM crash/replay and quota tests; measurement 10 rows 219.841 ms, 100 rows 1466.004 ms, 1000 rows 13293.911 ms apply (includes forced contention); not an SLA. Real LibreOffice 26.2.7.3 rejects workbook in inspectCalcExtension; exact extension missing from log. Added bounded diagnostic for synthetic workbook only; parser unchanged fail closed, no fake PASS. Seller evidence checker not reached. Preserve HOLD, no prior SHA evidence inheritance.

## GREEN-BASELINE-RQ.3 — LibreOffice 26.2 exact diagnostic on 2f40f7a4

Seller Edit 47406723059 job 145299146965: 88/89, no skips; synthetic Calc output showed exact extCalcPr stringRefSyntax=CalcA1ExcelA1 with the previously approved extension URI and namespace. Admit only that additional literal alongside ExcelA1, retain strict structure and all existing active-content exclusions. Negative checks added for unknown syntax, extra attributes and nested/sibling content in existing mandatory case. Actual real Office requalification pending. RustFS real infrastructure run 47406722983 success on 2f40f7a4, not transferable to a new SHA. No FAS promotion or activation.

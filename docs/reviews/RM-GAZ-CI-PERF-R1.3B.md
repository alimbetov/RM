# RM-GAZ-CI-PERF-R1.3B — executable shadow qualification candidate

Parent `78cccd034fa5efbbe3aa709a7e7764112d8ca429`; previous accepted application SHA `3012b27bc5aa2a351347c608204558f99aa7caee`. Add a separate advisory push-path triggered workflow on base_dev and a shadow manifest sealer. The new job is not among the 12 mandatory release gates. Push paths are limited to the shadow runner/workflow/sealer; workflow_dispatch is optional, not relied on. Existing full Domain PG and QR full PG, mandatory names, artifact consumers, release gate and impact policy remain unchanged. Exact-SHA checkout, Temurin 21 and existing Maven cache, clean isolated PostgreSQL 17, synthetic credentials, bounded 45 min candidate run; no mutating test retries. The existing combined runner executes Domain postchecks and Returns native OpenAPI verifier. Sealer requires all seven QR artifacts, validates Surefire counts and rejects failure/error/flaky/rerun cases, records test identities/outcomes/multiplicity digest and per-file SHA256, SHA/run/attempt. Six self-tests scheduled in new workflow; not yet actually executed here. Partial diagnostics may be uploaded on failure, but no completed seal is produced if candidate fails. Shadow manifest status explicitly NOT_ADMITTED, reuse FORBIDDEN.

Workflow inventory explicit new nonmandatory row; existing 44 blob hashes verified against parent tree, all 12 mandatory identities preserved. New blob is enrolled in the same candidate tree. No change to existing workflow definitions. No production Java, DDL, API, FAS or BSR promotion. The prior 78cc push CI was still running when the next increment was prepared; successor push can supersede prior admission. Do not attribute previous success to new SHA. Actual shadow and same-SHA legacy Domain/QR evidence must all complete successfully; compare test identities/outcomes/multiplicity, required 7 paths and their semantics, least-privilege SQL and named security/Returns checks, actual queue and job times, negative verifier tests; full parity NOT_YET_PROVEN. Never register shadow ZIP as either canonical artifact or count the same execution twice. Keep gate migration blocked until explicit reviewed acceptance. Production HOLD.

## R1.3B-RQ — actual same-SHA shadow acceptance (2026-12-09)

Execution SHA `c5c2463f1ddd40d0cc3252eefb0e842f5f8a41a8`, base_dev, 26/26 push workflows SUCCESS, all attempt 1. Independently downloaded and read four ZIPs; CRC and SHA256 verified against trusted GitHub metadata or accepted exact manifest. No historical evidence substituted.

| Artifact | Run | Artifact ID | SHA256 |
|---|---:|---:|---|
| Exact manifest | 48329041908 | 16300930453 | b9899365bd7ec9aa1e3e0ceb6603a9975a137f90cb40e9898f94b45da116bc06 |
| Domain PG | 48329042361 | 16298619599 | d40cb4a36b2194a40e05240e204c8b7a3fc30b0f20f410945cc115f56fac73c9 |
| QR full PG | 48329041999 | 16300559122 | 9d49d0d87ddb24d1e18accb9519dd4693f787639ca80926703c05cee70e52161 |
| Unified shadow PG | 48329042321 | 16299014364 | b473fb162bc2551a66b6f9658a396a79dfe576f41dbe4e0cd1afa007620991dd |

Offline three-way validator exit 0. Each archive 182 suites, 1731 executions, 1691 passes, 40 skips, zero failures/errors/flaky/rerun. Identity/outcome/multiplicity delta empty across all three, canonical SHA256 ee2f14b41771c0dd1cba3e033d35689532cc184f27fd556b0f68151c6daa9c7d. All seven QR required paths present, five JSON objects equal (not byte equality), SHA marker exact. Shadow seal contains 371 file hashes, all independently recomputed, run/attempt/SHA and disposition NOT_ADMITTED/FORBIDDEN verified. Global manifest 5829 executions, 748 skips, no errors/failures; workflow, QA-01B, development and management PASS; business/consolidated/production HOLD.

Actual [shadow job log](https://github.com/alimbetov/RM/actions/runs/48329042321/job/148392071286): 6/6 manifest self-tests, 8/8 preflight mock cases, Maven BUILD SUCCESS with 1731/40 skips, SELLER_EDIT_R0R1_38_OF_38_REAL_POSTGRESQL_EXECUTED, I01 8+5 methods, employee lifecycle 19, Returns six required cases and 15 reviewed routes. Existing synthetic role SQL ran within successful fail-closed runner before completion marker; not a new independent production role audit. Candidate accepted for this one shadow execution only.

| Job | Duration seconds | UTC start | UTC end |
|---|---:|---|---|
| Domain PG 148392307481 | 1457 | 14:55:19 | 15:19:36 |
| QR full PG 148392069937 | 1479 | 14:54:29 | 15:19:08 |
| Shadow PG 148392071286 | 1559 | 14:53:26 | 15:19:25 |
| Exact admission 148392080999 | 1456 | 14:56:26 | 15:20:42 |

Legacy pair 2936 runner seconds, candidate 1559, potential saving 1377 seconds (46.9%). Candidate is 80 seconds slower than maximum legacy job duration; no claim of shorter wall-clock critical path. This was a parallel three-way experiment, not a cost reduction in the actual run. Single sample, no p95. R1.3B-RQ actual shadow parity PASS; R1.3C design permitted, removal of legacy execution not yet admitted. Keep prior requirement of >=3 representative shadow cycles and strict migration qualification before switching. All 12 mandatory gates and existing 45 workflow definitions unchanged. FAS 106, Tasks 29/29, Feature Freeze ACTIVE, Production HOLD. Documentation successor must receive its own evidence.

# RM-GAZ-CI-PERF-R1.4C-RQ / R1.4D / R1.5A — actual acceptance and measured critical path

2026-12-10. Historical evidence accepted for exact SHA 887366b242349d24fb13bc5cde5c574565f4533d only, not for this documentation/profiler successor. Feature Freeze ACTIVE; canonical FAS 106 unchanged; production and business HOLD.

## R1.4C-RQ: independent raw archive acceptance

Downloaded original ZIP bytes from GitHub Actions, locally recalculated SHA-256 and checked CRC for all seven below; no reconstruction of originals.

| Artifact ID | SHA256 |
|---|---|
| 16398362768 PG-1 | 5ecc8951092fcb7030f2619461607343a01c553c82436bdc72602c67c1554247 |
| 16397623582 PG-2 | d0e21fe94fa2b9ce907f8b75bb0f6677736cf32554ee84e0acc828e97b4df1e0 |
| 16398078121 PG-3 | bed2e8452e16787275abe4f9d8b4cd6c209e4dba690c087b62bd4f0dcf4702ee |
| 16395229726 canonical | a616e4ec2f9f7113e5f25dbef57727f93e2b15d887bc2571f04799165c10a348 |
| 16397788551 exact | 0f9e2cdba2fb1c81669940adfa18631d84b13a93be8c667fdcaf3e679c9b8768 |
| 16398204874 development | 6a815e3f74c23d3dd796110708cb33b30b9fa621f0964fab68dc3293154b2aca |
| 16392414823 prior serial f1995339aa3a5a69f0e6e0e2291d380ee5f30434 | 017ec14e801fe851868ab8a240f94155f8e570c0ae4dd99b9c507ddc3abc00ec |

377/377 source and 378/378 aggregate per-member hashes matched; 364/364 Surefire files byte-identical to disjoint source union; console and SQL role log bytes match source per shard. Native OpenAPI files match source PG-3. Full XML testcase identity+outcome multiset equal to accepted historical serial archive: 182 suites, 1731 cases, 1691 pass, 40 skip, no errors/failures. All five native JSON documents semantically equal to serial; historical comparison is parity only, never admission reuse. Canonical lineage matches exact and development manifests; 12/12 READY attempt 1, 20 counted mandatory artifacts plus 3 source archives, 4098 executions/3390 pass/708 skip/0 failures/errors; 708 skip rows. QA01B, workflow, development, management PASS; evidenceErrors empty. RET04 target/full evidence recorded PASS with 56 core cases and 147 full suite tests. Other 19 mandatory archive bytes were verified by actual CI, not independently downloaded in this pass. Technical canonical cutover R1.4C-RQ ACCEPTED at historical SHA; no production admission.

## R1.4D consumer reconciliation

Actual Domain run 48526023432; Exact run 48526023342; Development run 48526023669. Aggregate job 149094812705 successful; 19 canonical + 13 shard contract tests PASS. Exact job 149080841739: 325 Python tests PASS and actual canonical accounting assertion successful. Development job 149080842172: 25 tests and actual live observation PASS (metadata-only). Both logical consumers DOMAIN_FULL_PG and QR_FULL_PG point to canonical artifact 16395229726; independent H2, PII, targeted QR and Returns upgrade remain. Main/PR/dispatch serial route remains in source but has not been live-qualified here. Branch GET reports protected=false, required checks off/empty; repository rulesets GET returned []; detailed branch protection returned HTTP 403; effective branch rules endpoint unavailable. External integrations outside repository not enumerated. R1.4D INTERNAL PASS / EXTERNAL OPEN; no change to settings or gates.

## R1.5A/C measured timing baseline

API push workflow creation 10:32:16 UTC; latest completion Exact 10:56:50 UTC: actual full observed 27-workflow wall time 1474s (24m34s). Do not confuse this with 959s measured from first PG shard start in job logs. Domain matrix job timestamps from canonical source metadata:

| Shard | Queue from Domain creation | Job duration | Surefire suite seconds sum |
|---|---:|---:|---:|
| PG-1 | 512s | 766s | 648.407 |
| PG-2 | 659s | 733s | 614.628 |
| PG-3 | 857s | 481s | 398.776 |

Queue from workflow creation is an approximation of scheduling delay, not provider-internal queue telemetry. W3-Q1 completed 10:51:31 (1155s), EVT completed 10:49:42 (1046s); they also exceed the 900s target. The 10–15min target is NOT achieved. No changes to runner allocation or parallelism in this increment.

Two actual archive observations (prior serial vs current matrix): largest suite QrWarehouseHandoverQualificationTest 492.945 -> 648.407s; AnalyticalJobFoundationQualificationTest 317.19 -> 380.103s; IamNativeHttpQualificationTest 121.81 -> 129.258s; AuthorizedPlacedPreviewQualificationTest 109.66 -> 101.229s. Current sum 1661.811 suite seconds vs serial 1347.449; not wall time. PG-1 is already a single intact suite; do not split multi-JVM, concurrency or security tests without independent semantic/fixture qualification. Highest leverage: scheduling/capacity and safe setup profiling before rebalancing.

R1.5B observation: all five Domain test jobs restored Maven cache on primary key; PG preflight 39.354/42.057/23.921s; H2 38.141s; PII 30.931s; no retry needed in observed cycle. Retain current clean target and bounded dependency-only recovery (14/14 tests) until a new verified optimization candidate exists. No test retry, skip, cache of qualification outputs, or untrusted mirrors.

## Executable advisory profiler

.github/scripts/rm_ci_perf_profile.py reads downloaded canonical ZIP and caller-supplied trusted archive SHA-256, checks CRC, unique inventory and seal hashes, parses suite timings and reports NOT_ADMITTED / reuse FORBIDDEN. It is an offline measurement tool, not an admission verifier; callers must obtain digest from trusted GitHub metadata. No workflow execution behavior changed. Local five synthetic tests PASS (valid, wrong digest, tampered member, nonfinite timing, missing suite); replay on both original canonical ZIPs yields 182 suites each. Local tested git blobs: profiler 736ebb1e8c388ebb4ae42878be6db357314e48fd, test e93be9266d679898d5e5b960744dc04c9a8528bf.

R1.5A measurement implemented, optimization pending. R1.5B/C measured, optimization pending. R1.5-RQ requires 3 sequential clean fresh candidate cycles including same coverage, source provenance and complete workflow wall-time measurements. R1-FINAL OPEN. Do not reuse historical evidence for successor, weaken mandatory gates, change FAS or declare production readiness.

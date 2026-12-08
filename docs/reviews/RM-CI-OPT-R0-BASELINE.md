# RM-CI-OPT-R0 — measured regression cost and safe optimization worklist

Baseline `d8cfac83bc8cdf4a37ea104f3ed1b8a7978ed395`, exact-SHA FAS audit still open. Measurements from actual job/step metadata and Maven class summaries, not extrapolated speedup. No workflow, test, skip, timeout, branch protection or evidence-reuse policy changed. Existing selective allowlist is SHADOW_ONLY, default FULL_REQUIRED, evidenceReuse FORBIDDEN; respect those gates.

| Job / step | Elapsed seconds | Evidence |
|---|---:|---|
| Domain Security H2 attempt 2 | 206 | [47423029618 / 145559110578](https://github.com/alimbetov/RM/actions/runs/47423029618/job/145559110578); test step 170 s |
| Domain Security PostgreSQL | 1482 | job listing; test step 1432 s; 1690 / 37 skipped |
| QR07 full PostgreSQL | 1407 | [47423029673 / 145356244688](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244688); Maven 1371 s; 1690 / 37 skipped |
| QR07 targeted | 298 | [47423029673 / 145356244827](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244827); 90/90, RET04 named SQL evidence; not interchangeable with full suite |
| W3-Q1 | 467 | [47423029831 / 145356245193](https://github.com/alimbetov/RM/actions/runs/47423029831/job/145356245193); historical seeds, named suites and populated evidence |
| Returns 0300 populated | 112 | [47423029673 / 145356243924](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356243924); separate historic binary necessary |
| Exact-SHA observer | 1515 | [47423029930 / 145356278475](https://github.com/alimbetov/RM/actions/runs/47423029930/job/145356278475); polling, not equivalent compute; internal HOLD |
| Development observer | 1501 | [47423029748 / 145356309733](https://github.com/alimbetov/RM/actions/runs/47423029748/job/145356309733); polling, internal DENIED |

Both full PG jobs execute 1690 test cases with 37 skipped: 3380 invocations, 3306 passes; 2889 s combined job time, 2803 s combined Maven steps. Maximum hypothetical job-time saving from eliminating the QR07 full job's duplicate execution is 1407 runner-seconds (~23m 27s) on this observed baseline, NOT wall-clock reduction (parallel jobs), and not yet authorized. Exact test identities, context, env, artifact and admission contracts must be reconciled first. Domain Security uses verify, explicit resolved child classpath, pool max4/min1 and cleans target; QR07 uses test, cache maxSize4, inherited Surefire classpath, own timeout, fresh PG17. Counts alone do not prove equality. Named QR07 SQL, OpenAPI, populated upgrade and separate real infra gates cannot be removed.

| Largest suites (full PG QR07 / Domain) | seconds |
|---|---:|
| QrWarehouseHandoverQualificationTest | 500 / 520 |
| AnalyticalJobFoundationQualificationTest | 324.9 / 329.4 |
| AuthorizedPlacedPreviewQualificationTest | 113.4 / 123.1 |
| IamNativeHttpQualificationTest | 105.7 / 105.3 |

QR07 full four suites sum 1044 s, ~76% of 1371 s Maven step; first two 824.9 s, ~60%. Optimize these before tiny unit cases; preserve JVM crash, real lock interleavings and SQL assertions. H2 order-dependent failure at same source must be isolated: compare exact class ordering, DB/session settings and shared fixtures, repeat full H2 in different orders, do not drop CHECK or force a passing order.

## Increment sequence after FAS

OPT.1 capture named per-test exact-SHA XML identity, status, timing, class/context/cache and execution environment; compare full suites as multisets incl parameterized cases and skips; verify artifact provenance and strict admission. OPT.2 canonical single full PG producer candidate with distinct validator consumers (QR07 native verifier, seller/lifecycle/I01 and source inventory) on same SHA, explicit immutable artifact digest plus original required check contract, only after separate A/B proof and authorization; keep current mandatory duplicate executions until then. OPT.3 improve test fixture/context reuse and startup/compile redundancy using measured profiles; never share mutable state across isolated actors/DBs or collapse independent JVMs. OPT.4 evaluate bounded parallel shards on separate DB/ports, ensure no cross-shard evidence gaps and exact method set/required gate comparison; no concurrent same-schema execution by default. OPT.5 prove H2 determinism, PostgreSQL exact-SHA coverage/no new skips and strict release evidence, measure elapsed critical path and runner minutes independently. OPT.6 only then change execution policy with explicit approval and compare multiple clean runs.

No measured acceleration yet. Baseline is measurement and design only; FAS and strict admission first. 

# RM-FAS-SCHEDULER-Q3 — final distributed qualification candidates

Status OPEN; exact execution not accepted. Reviewed base `2b21d2f86d7db462ffa238fb2886e11e2fb758d8`. Existing Q1/Q2 targeted jobs 47378255946 and 47379027687 were queued with zero artifacts at inspection.

Q3.2: schedulerIndependentJvmClaimL2L3CrashPg and SchedulerPhaseCrashWorker add six independent process halts at beforeCommit/afterCommit of real claim, L2 receipt/contribution, L3 day stamp/cells/membership transactions. Test-only transaction manager adapter registers synchronization on the actual transaction; production services, tables and fencing unchanged. Parent verifies rollback vs committed effects, monotonic attempt token, one generation and final 225 KZT oracle. L3 stable cell identity checked after resumed conditional rebuild. Existing historical replay fixture and short child lease are test-only. Execution pending.
Q3.1, Q3.3-Q3.6 remain open until actual evidence. No AUDITED or production release claim.

Q3.3: expanded existing real TLS fixture to alternate 429/503 through exhaustion, assert no premature claim at every persisted backoff and no claim after provider recovery on terminal FAILED. No real-time 60/300/900 second waits; existing test-only scheduling advance retained. Execution pending.
Q3.4: schedulerTwoJvmMixedQueuePg + SchedulerMixedProcessWorker. Two independent JVMs start with opposite job types, observe simultaneous RUNNING claims, then consume one shared mixed queue with fact budget 1/period budget 2. Parent checks four completed jobs, no dangling leases, NIGHT attempt growth and owner/rollup amount parity, INTRADAY PARTIAL vs MISSING with no generation publication. Worker logs include elapsed and per-step p95/max diagnostic samples. This is a bounded multi-process workload, not a long sustained Kubernetes benchmark. No production latency threshold authorized; actual load evidence remains open.

## Q3.5/Q3.6 evidence checkpoint

At the last inspection:
- Q2 source `f6345988bb295a294fe2287a3c82374a422c44e3`, targeted run [47379027687](https://github.com/alimbetov/RM/actions/runs/47379027687) queued, no artifacts.
- Q3 crash source `cf2c93882c532b00a189ef1ee372eb0a09677122`, targeted run [47379585038](https://github.com/alimbetov/RM/actions/runs/47379585038) queued.
- Q3 mixed source `908b068f1e5f8a64579fe23eb018acf7e78a90ba`, targeted run [47379784086](https://github.com/alimbetov/RM/actions/runs/47379784086), job 145204453208 queued, no artifacts. Exact-SHA run 47379784082 pending at inspection.
- Static source-to-registry reconciliation at Q3 mixed SHA: 43 test methods, 43 registered, no missing/extra. Not a compiled or executed count.

The canonical module progress index alone is updated; no operation/controller or service AUDITED evidence is added. The scheduler is an internal execution contour, no HTTP route invented. Q3.1 actual regression recovery, Q3.3 actual retry execution, Q3.5 independent artifact/JUnit verification and Q3.6 acceptance remain open. Q3.4 sustained load/resource envelope remains unqualified; bounded mixed worker timings cannot substitute for a production SLA. Next action: inspect actual runner results and recover defects before any more speculative expansion of test scope. No mandatory checks disabled. No release admission.

## Q3.1 — Integrated PostgreSQL regression recovery (6f66c47e)

Both full regression jobs (Domain Security [145312582290](https://github.com/alimbetov/RM/actions/runs/47410500390/job/145312582290), QR07 [145312407613](https://github.com/alimbetov/RM/actions/runs/47410500123/job/145312407613)) reported 1690 tests, 0 failures, 4 errors, 37 skipped. AnalyticalJobFoundationQualificationTest: 43 tests, 4 errors, zero skipped. Four scheduler fixtures used ZoneOffset.UTC (ID Z), rejected by the existing explicit IANA-zone contract before the relevant scheduler assertions. Use named Etc/UTC in these four Policy constructions; retain ZoneOffset.UTC for actual timestamp offsets, all production policy/transactions and existing tests unchanged. The 39 other scheduler tests passed on 6f66c47e; four affected tests require actual execution. No AUDITED or SLA claim; exact-SHA requalification pending.

## Q3.5 — actual bounded execution at d8cfac83bc8cdf4a37ea104f3ed1b8a7978ed395

[47423029673 / 145356244688](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244688) attempt 1 and Domain Security original PG job 145356314042 both successful. Logs: AnalyticalJobFoundationQualificationTest 43/43, zero skip/error/failure; 324.9 s and 329.4 s. RM_SCHEDULER_MIXED_WORKLOAD: 26 steps (24 NIGHT, 2 INTRADAY), 22 yields, p95/max 64/65 ms and 72/80 ms. This establishes execution after IANA fixture repair, not sustained production SLA. [artifact 15891157264](https://github.com/alimbetov/RM/actions/runs/47423029673/artifacts/15891157264) SHA-256 `abaf1f1af67ffe12c056b625e74a8e1690fdb34f18669d6ca1613d2c7298e881`. Actual class-level acceptance; independently downloaded individual XML/child-log checksum reconciliation remains open, no new controller denominator. No scheduler code change, no production admission.

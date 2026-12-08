# RM-FAS-SCHEDULER-Q1 — distributed execution candidates

Status: SAVED CANDIDATE / execution not verified / no AUDITED. Base inspected: `50703e4f153d97d87475dad761cc8c984565505c`. Scope remains internal NIGHT/INTRADAY, no new API, policy or runtime dependency.

| Increment | Candidate evidence | Residual |
|---|---|---|
| Q1.1 | schedulerAutomaticClosedDayOwnerReplayPg | Manual invocation of real tick; actual worker and automatic planner; legacy historical owner rows through existing canonical appender fixture, not real historical time-travel owner commands. Requires PG execution. |
| Q1.2 | schedulerIndependentJvmActivationCrashPg + SchedulerCrashWorker | Two actual JVM halts: before activation commit after fenced completion, then after commit on takeover. Prepared generation, not full pipeline crash matrix. Requires execution; compute-step and claim pre-commit crash remain. |
| Q1.3 | schedulerDownscaleRequiresDrainAndOriginalCapRecoversPg | Preserve existing fail-closed downscale policy. Original cap recovers high expired slot, then drain, then smaller cap. Requires execution; cross-tenant mixed fairness remains. |
| Q1.4 | OPEN | Actual HTTPS/OIDC transport fault and recovery matrix. |
| Q1.5 | OPEN | Mixed multi-process workload and predeclared resource/performance budgets. Q1.1 includes statistical parity candidate, not load evidence. |
| Q1.6 | OPEN | Three new methods added to DIAGNOSTIC_ONLY targeted case registry. Mandatory exact-SHA admission and artifact verification not established. |

No production code changed. Existing INTRADAY fence on unresolved NIGHT remains intact. Shared canonical FAS register intentionally not promoted before actual accepted evidence. Child crash logs remain in target; use CI job logs and JUnit reports for diagnosis. No local Maven/PostgreSQL execution in this checkpoint.

## Q1.3/Q1.4 — second candidate

Added schedulerBlockedNightDoesNotStarveForeignIntradayPg and schedulerIntradayActualHttpsFaultRecoveryPg. The latter starts an isolated child JVM with an ephemeral loopback HTTPS issuer and real production token/JWKS admission. Cases: closed connection and oversized response (bounded retry and same-job recovery), signed wrong client (blocked), HTTP 503 (current fail-closed blocked policy), redirect (not followed, blocked). The test advances only retry eligibility timestamps; it does not waive attempt/ack fences. Current 503 behavior is recorded, not silently changed to retry. No external IdP or production credentials. Child process logs added to existing targeted evidence artifact. No test execution or mandatory admission established. Multi-pod performance budgets remain open; local TLS fixture is not production IdP interoperability evidence.

## Q1.5 — concurrent worker candidate

schedulerTwoJvmConcurrentNightOraclePg starts two independent JVMs on distinct tenant scopes. Both use the real planner and job service; a two-stage test barrier confirms simultaneous RUNNING rows in two distinct slots before either executes the bounded NIGHT steps. Both produce distinct generation pointers and owner SQL versus L1/L2/L3 totals (300 / 125 KZT). Per-worker elapsed milliseconds and bounded step counts are diagnostic samples, not a benchmark or latency SLA. Child logs included in existing targeted artifact. Kubernetes/pod resource contention, sustained mixed NIGHT/INTRADAY workload, percentile budgets and exact-SHA acceptance remain OPEN. No runtime changes or new dependency; no test result claimed.

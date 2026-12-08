# RM-FAS-SCHEDULER-R1 — static audit checkpoint

Status: OPEN / STATIC_REVIEW / production HOLD. Reviewed exact source SHA `9961ece31c9d125d47c637784852cfd979acaa22`. Scope: approved NIGHT/INTRADAY only; no new endpoints, business features, dependencies or release authorization. Normative basis: RM-SFC-SCHEDULER-R1 and RM-FAS-AUDIT-REGISTER. Scheduler is an internal execution contour; HTTP controller denominator is not applied to this checkpoint.

## Observations

- AnalyticalLifecycleScheduler: bounded single-thread executor with SynchronousQueue, explicit pilot scopes, separate planning/execution gates, bounded round-robin discovery, shutdown admission monitor.
- AnalyticalJobRepository: PostgreSQL clock, row locking with SKIP LOCKED, immutable generation, attempt tokens, tenant/slot uniqueness assumptions, current-policy checks, retry budget, transactional completion fence.
- AnalyticalJobService: renew before/after bounded rebuild; stale attempts cannot publish; activation uses existing generation engine.
- IntradayWorker: explicit tenant service scope, HTTPS client credentials, no redirects, bounded token body, signed service actor, uncertain completion check.
- AnalyticalJobFoundationQualificationTest: 33 @Test methods (24 scheduler-prefixed, seven repository/foundation, two historical analytics); PostgreSQL environment condition. Test presence is not execution evidence.

## Findings / residual qualification

| ID | Priority | Disposition | Evidence and required closure |
|---|---|---|---|
| SCH-01 | P0 | Evidence gap | schedulerRealOwnerFactsResumeAfterCrashPg abandons a claim in one JVM, waits for expiry, resumes with new worker; real JVM termination before/after commit and independent process takeover remain to be demonstrated. |
| SCH-02 | P0 | Evidence gap | Same test explicitly uses test-only enqueueNight scope rather than automatic closed-day planning. Prove actual scheduled tick -> plan -> claim -> owner facts -> durable generation -> atomic publication. |
| SCH-03 | P0 | Candidate risk | AnalyticalJobRepository.claimOnce rejects any RUNNING row above configured cluster limit before expired reconciliation, which is restricted to slots <= limit. Verify downscale with live/expired slots; existing drain requirement may be intentional. Do not silently change policy; document or fix recovery within approved scope. |
| SCH-04 | P0 | Candidate risk | claimOnce excludes INTRADAY while NIGHT is PENDING/RUNNING/BLOCKED/FAILED. Verify intended fail-closed semantics, missed slots, recovery and bounded fairness across tenants. Do not relax NIGHT fence to gain throughput. |
| SCH-05 | P0 | Evidence gap | IntradayWorker.token uses real HTTPS client credentials; qualify transport failures, non-200, bounded response, invalid identity and recovery using real TLS fixture. Existing signed actor tests do not alone prove HTTP transport. |
| SCH-06 | P1 | Evidence gap | Qualify actual multi-process/pod mixed workload, lease renewal and resource bounds under approved budgets. No invented performance SLA. |
| SCH-07 | P0 | Evidence gap | .github/qualification/rm-intelligence-targeted.json explicitly DIAGNOSTIC_ONLY; full mandatory admission remains separate. |
| SCH-08 | P0 | Evidence gap | No accepted Scheduler execution evidence in canonical register at inspected SHA. Require JUnit method results, exact SHA, run/job/attempt, artifact digest and dependency applicability. |

## Current CI observation

At inspection of the reviewed SHA, Domain Security and PostgreSQL run [47375225607](https://github.com/alimbetov/RM/actions/runs/47375225607) was in progress, Development Admission 47375225573 and Exact-SHA Qualification Admission 47375226001 were cancelled. No targeted Intelligence run in returned push runs for this SHA. These are observations at inspection, not final outcomes. No test execution or artifact verification was performed by this audit. No AUDITED marker is awarded.

## Next package

RM-FAS-SCHEDULER-Q1: Q1.1 actual automatic NIGHT owner journey; Q1.2 independent JVM crash before/after commit and expired takeover; Q1.3 cluster downscale/fencing and cross-tenant fairness; Q1.4 INTRADAY HTTPS/OIDC failure and recovery; Q1.5 mixed workload and owner oracle; Q1.6 exact-SHA evidence admission and canonical register reconciliation. Keep existing normative fences, no MVP expansion. Shared canonical register is deliberately not modified in this checkpoint to avoid parallel writer conflict and unearned acceptance; reconcile after evidence acceptance.

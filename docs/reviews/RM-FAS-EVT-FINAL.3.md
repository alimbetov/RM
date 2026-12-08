# RM-FAS-EVT-FINAL.3 — Concurrent execution, lease fencing and JVM crash recovery

Source baseline 6f347854cd35988f3e615084e17fe9990d6330d2. Existing approved simulation scope only; no production Java, DDL, controller, transport or scheduler changes. Prior FINAL.2 exact-SHA 6c84f16423208641dadeea926b36854ec106b7c9: observed dedicated EVT run 47377469832 queued (jobs 145196271556 and 145196272178); Domain Security and Exact-SHA runs cancelled. No evidence promotion.

## Findings
- EVT-FAS-03/04: existing CLAIM/COMPLETE/RETRY crash tests and same-process IAM lifecycle tests do not independently prove recovery of a committed old lease after actual rehire, or persistence of terminal UNKNOWN across process death.
- EVT-FAS-EVIDENCE-03: prior XML verifier checked crash markers at suite level, allowing a marker from a different test to satisfy the check. Bind markers to owning testcase; assert exactly one occurrence per expected mode.

## Candidate
- `simulationIndependentJvmExpiredLeaseAfterRehirePg`: actual child CLAIM_POST halt (82), real IAM offboard + versioned rehire + role reassignment, synthetic lease expiry, independent child CLAIM_EMPTY, SQL DEAD/attempt/cleared lease/no notification and immutable generation oracle; old replay stays retired, fresh source succeeds.
- `simulationIndependentJvmUnknownOutcomeIsTerminalPg`: real child completion UNKNOWN + halt (86), independent child CLAIM_EMPTY, deny stale ACCEPTED and RETRYABLE, exact enqueue replay cannot revive, SQL terminal intent and history, no notification.
- Existing child modes retained; CLAIM_EMPTY and UNKNOWN_POST added. Synthetic lease timing is not a real-time SLA test. No external transport or crash inside database COMMIT protocol claim.
- Mandatory manifest 62/62 test methods at source review, five independent-JVM tests mapped to their own expected markers. Additional four child launches; existing workflow timeout unchanged pending measured evidence.

## Admission
Static review only. Compilation, real PostgreSQL execution, XML marker capture and exact-SHA admission not yet observed. No AUDITED promotion; production HOLD. Preserve register rows of parallel modules. Next verify CI and resolve inbox historical visibility contract in FINAL.4.

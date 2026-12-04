# RM-FAS-SCHEDULER-Q2 — regression recovery and evidence admission

Status: OPEN / candidate source / no execution acceptance. Base inspected: `c8655f8d74f2e6aa857c38f49bbd1aad2c37107a`.

Q2.1: Q1 targeted runs 47377625900, 47377988618, 47378255946 were queued with zero artifacts at inspection. No compilation or JUnit result inferred.
Q2.3: Explicit token HTTP 429 and 503 are now classified as temporary provider unavailability and use the existing PostgreSQL retry schedule (60/300/900 seconds, FAILED on fourth consecutive failure). No new retry engine, no Retry-After policy added; other non-200 responses and invalid identity preserve existing fail-closed disposition. Existing RETRY return value may accompany the terminal FAILED row: durable state is authoritative. Updated real TLS/JWKS fixture tests both recovery and exhaustion, 401/redirect/wrong client rejection, original close/oversize recovery, and no acknowledgement on failures. Expected assertions only, not executed.
Q2.2/Q2.4/Q2.5/Q2.6 remain OPEN until further qualification. No change to MVP scope or canonical AUDITED register.

Q2.2 candidate: schedulerIndependentJvmComputeReceiptCrashPg and SchedulerComputeCrashWorker. Real independent JVMs halt at beforeCommit and afterCommit of a selected L1 PLACED fact effect/receipt transaction, using the existing bounded rebuild and a test-only handler wrapper. Parent checks rollback/one durable receipt, retained previous receipts, lease takeover and single generation publication with 200 KZT L3 parity. Historical owner replay fixture; short lease and explicit step invocation are test-only. L2 and L3-specific crash points and claim precommit remain separate gaps. Actual execution pending.

# RM-SIM R1.0–R1.1 — deterministic core foundation

Baseline: a54ac41c8680a174c52549cca53c7cf6687ea784 (26 successful workflows; module-postgresql skipped). Historical count 1291 is not independently verified.

Test-only, single-threaded, seeded scheduler, monotonic virtual clock, insertion-order ties, bounded execution and fail-stop trace. Replay compares successful execution traces from a freshly constructed scenario; it is not a persisted business-state replay or concurrency proof. Callers must supply deterministic actions and fresh fixtures. No existing test or production source changes. R1.2 real IAM actors and tenant scope, service adapters, durable evidence, independent business oracles and PostgreSQL qualification are subsequent increments. Admission requires targeted tests and exact-SHA regression; no production admission implied.

## R1.1Q
Explicit mandatory execution inside exact-sha-manifest, twice in separate Maven invocations. Twelve named tests, zero skipped/errors/failures per invocation, fresh XML and attempt-scoped evidence. Includes 32 seeded scenarios, stable nested scheduling, invalid boundaries and reproducible fail-stop traces. Replay is in-memory trace comparison, not persistent recovery or business-state equivalence. Actual CI PASS remains required before R1.2. No changes to existing regression suites or admission requirements other than this additional gate.

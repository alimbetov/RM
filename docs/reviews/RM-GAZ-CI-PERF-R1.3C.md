# RM-GAZ-CI-PERF-R1.3C — admission consumer migration design

Input: accepted single shadow parity at `c5c2463f1ddd40d0cc3252eefb0e842f5f8a41a8`, see RM-GAZ-CI-PERF-R1.3B.md. Design only; no mandatory workflow disabled, no evidence reuse enabled.

## Target
One full PostgreSQL producer executes combined Domain+Returns postchecks and publishes sealed raw evidence. Domain and QR logical consumers retain separate obligations, without representing a second independent full test execution. Dedicated H2, populated PII, targeted QR, Returns 0300 historical upgrade and all other specialized jobs remain separate. Existing workflow identities remain mandatory until explicitly reviewed gate migration.

## Atomic migration candidate
1. Extract canonical runner/postchecks from shadow and legacy copies; preserve exact existing semantics, including Maven verify, child JVM classpath, Hikari and context settings, least privilege SQL and Returns 15-route verifier.
2. Define single producer provenance (repository, branch, exact SHA, event, workflow identity, job conclusion, run/attempt, artifact ID, digest and raw per-file hashes). Domain and QR logical result references must bind to this same verified producer; reject stale, missing, ambiguous, expired, failed and cross-attempt artifacts. Never copy ZIP under old names as fabricated independent execution.
3. Reconcile mandatory list in exact workflow, QA-01B, RET04 global verifier, management/BSR/FAS and release consumer semantics; preserve explicit role/SQL/HTTP checks and all required raw artifacts. Count one execution once; distinguish unique cases, actual execution counts, and logical consumer coverage. Do not silently reinterpret 5829 historical execution totals.
4. Add negative tests for forged producer, wrong job/run/attempt, substituted ZIP/digest, absent QR report/OpenAPI, changed skip identities, failed/flaky cases, duplicate logical aliases, missing dedicated target/upgrade proofs, stale HEAD, and forbidden prior-SHA reuse. Require strict fallback to current legacy execution when qualification cannot be established.
5. Complete >=3 representative successful same-SHA shadow cycles (1/3 observed). Review branch protection and external consumers before atomic cutover; all mandatory identities and inventory blobs reconciled in same commit. Actual fresh full CI and artifact comparison required. No bypass or automatic release admission.

## Performance after cutover
46.9% potential runner-time saving in one measured pair, no demonstrated wall-clock gain. Profile per-suite timing and isolate safe parallel shards using independent PG instances; maintain all cross-domain and multi-JVM tests intact. Measure queue, runner seconds, job and end-to-end wall time on representative successful cycles. Target 10–15 minutes remains a goal.

Status: R1.3C DESIGN_READY, EXECUTION_MIGRATION_BLOCKED pending comparative and negative qualification. No change to canonical FAS/BSR or production admission.

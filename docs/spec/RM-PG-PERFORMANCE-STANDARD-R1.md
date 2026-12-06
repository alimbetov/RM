# RM-PG-PERFORMANCE-STANDARD-R1 — единый стандарт производительности PostgreSQL

**Owner directive, 2026-12-06:** один исследовательский пилот Radar → применение по аналогии в CRM, Sales, Inventory, Intelligence, Scheduler, EVT, Reporting, Audit. Не повторять полный перебор физической модели и JIT для каждого модуля. Не расширять MVP. Обязательные функциональные, security, concurrency, populated-upgrade и exact-SHA gates сохраняются.

## 1. Принятое решение по физической модели
Историческая квалификация на ветке rm-radar-hash64-poc, SHA `3e5615aa497a5c310f6fb0ba88e4138fc077f0c9`, [run 47617829337 / job 145981898968](https://github.com/alimbetov/RM/actions/runs/47617829337/job/145981898968), attempt 1 SUCCESS. [Artifact 15974258730](https://github.com/alimbetov/RM/actions/runs/47617829337/artifacts/15974258730), SHA-256 `8957c5bca6a9fd15734fd85db7843ca95bdacd207eb12d8b449a597ba9fb3da7` independently recomputed. JUnit 1/1 pass (549.387s); 380 unique cells, 11400 positive samples, quantiles/JSON plans checked; 24/24 new generic pruning cases. 164000 tasks, 65 tenants; static JDBC measurements, not service/concurrent SLA.
| Layout | MiB total | Hot EARLY_50 hybrid p95 ms range | Median paired p95 ratio to heap hybrid (16 variants) |
|---|---:|---:|---:|
| Heap | 253.094 | 0.722–2.557 | 1.0000 |
| HASH8 | 255.219 | 0.820–2.677 | 1.0703 |
| HASH16 | 258.047 | 0.850–2.679 | 1.1570 |
| HASH32 | 262.188 | 0.934–4.644 | 1.2717 |
| HASH64 | 268.680 | 1.110–3.380 | 1.4411 |

**Decision:** retain heap for TASK and default to existing physical layouts for other domains. No generic repartition migration. Preserve existing qualified partitions (including audit where applicable); targeted physical changes only for a concrete operational/volume requirement or incompatible constraint. Do not treat 164k skewed static fixture as universal capacity proof. No global JIT or forced plan mode. Use indexed candidate-first projection where existing history aggregation dominates. See previous [POC report at accepted experimental SHA](https://github.com/alimbetov/RM/blob/3e5615aa497a5c310f6fb0ba88e4138fc077f0c9/docs/reviews/RM-RADAR-HASH64-POC-R1.md). This decision narrows the default in RM-PARTITIONING-R1; its integrity/DDL constraints remain binding.

## 2. Normative implementation template
- Existing domain owner and transaction boundaries; tenant_id leading compound keys for tenant-scoped reads/constraints where required. Global IAM/KMS/business uniqueness not silently redefined. Preserve all existing FKs, evidence immutability, grants and privileges.
- B-tree aligned with equality/range/order/keyset, partial index for exact stable predicate; no redundant indexes by default. Date+unique stable tie-breaker; filter visibility, tenant, state and semantics before limit. No OFFSET pagination on large mutable histories (existing internal optimization fence OFFSET 0 is not pagination).
- Candidate-first read for expensive historical computations, bounded enrichment after fully validated page. Existing state/event owner is authoritative. Projection stores only necessary deterministic facts; no cached permissions, time-dependent classifications or sensitive copies.
- Atomic owner state+event+projection write in one PostgreSQL transaction. Source-version/policy fence, idempotency and rollback. Incremental computation only where equivalent; retain bounded canonical recomputation for legacy/invalid histories and reconciliation. Missing/stale/invalid is not zero or omission. No production switch until current generation/coverage fence, owner writer inventory and recovery qualified. QUALIFIED historical observation is not ACTIVE.
- Fresh IAM admission and live RBAC before LIMIT, tenant isolation, native HTTP/OpenAPI semantics unchanged. For Scheduler/EVT queues preserve claim/lease/ordering and retry semantics; Inventory preserve conservation and exactly-once accounting; Intelligence preserve immutable snapshot/policy/watermark rules.
- Additive Liquibase only for necessary schema changes, H2 compatibility, populated PostgreSQL upgrade/rollback, real DB evidence. No Redis/RabbitMQ introduction. No global settings change. Prefer reuse existing qualified schema and code, not automatic new projection per table.

## 3. Rollout
| Package | Existing journey scope | Approach | Status |
|---|---|---|---|
| PG-R1 / RADAR-OPT-R1 | Physical layout decision | Heap retained, pilot evidence above | DECIDED |
| RADAR-OPT-R2 | Calendar EARLY_50 | Indexed candidate-first in existing shadow mechanism only | R2-Q REGRESSION RECOVERY |
| RADAR-OPT-R3–6 | Writer, coverage, owner concurrency | Incremental equivalence, current generation fence, native/RBAC, actual mixed workload | OPEN |
| RADAR-OPT-R7–FINAL | Capacity and FAS | Targeted capacity if needed, exact SHA, no migration unless justified | OPEN |
| PG-ROLLOUT-W1 / PG-R2 | CRM Customer360 / interactions | Reuse bounded read/index/history pattern, existing grants, PII/KMS fence | OPEN |
| PG-ROLLOUT-W1 / PG-R3 | Sales order history | Stable ordering, immutable snapshots, replay and state transitions | OPEN |
| PG-ROLLOUT-W1 / PG-R4 | Inventory movement | Keyset, bounded reads, reservation/stock conservation | OPEN |
| PG-ROLLOUT-W2 / PG-R5 | Intelligence ABC/XYZ | Reuse source facts and snapshot policy, no duplicated calculation | OPEN |
| PG-ROLLOUT-W2 / PG-R6 | Scheduler claim/due/history | Preserve SKIP LOCKED semantics where applicable, lease fencing, retries | OPEN |
| PG-ROLLOUT-W2 / PG-R7 | EVT inbox/delivery | Existing recipient generation, deletion/anti-resurrection, outbox consistency | OPEN |
| PG-ROLLOUT-W3 / PG-R8 | Reporting registry | Existing immutable delivery, keyset, recipient ACL | OPEN |
| PG-ROLLOUT-W3 / PG-R9 | Audit journals | Existing qualified partition/retention policy and immutable evidence | OPEN |
| PG-FINAL | Cross-domain and FAS | Exact-SHA regression, operational audit, frontend readiness | OPEN |

Each wave: read actual owner/schema/query and existing qualification; reuse standard directly for applicable deficiencies (no repeat partition-count factorial), leave already conformant code alone; record table/query/constraint inventory, patch only needed changes, existing owner/PG/FAS tests and evidence, targeted representative checks for changed hot path. Exceptions documented for business constraints and regressions. No unverified PASS or AUDITED. Existing performance gates (Radar service p95 <=200ms, command degradation <=10%) and all other module gates unchanged. Optional engineering targets are not release thresholds. No scaling project that delays frontend without confirmed need.

## 4. First integration package
Base source `75966ecae676c32e65ca4a212105b2b501fd4820`. PERF-POC-01/03 and FE-RAD-001/003/004: transfer accepted EARLY_50 candidate into TaskCalendarQueryService.prepareShadow only, generalized live personal/manager scope and states. Preserve current listScoped authoritative query, no writer/shadow default change, no API or migration. Existing shadow coverage and EXCEPT ALL guard retained, candidate only for sole EARLY_50 + COMPLETED. Extend two existing named PG qualification cases (no test-manifest reduction) for real owner task lifecycle, personal first/next, state/perspective, cross-tenant source, stale/missing projection, backfill and live hierarchy transfer. Not production activation; next RADAR-OPT-R2-Q actual test/manifest acceptance, then writer and generation fence.

## RADAR-OPT-R2-Q — actual integrated evidence and fixture recovery (2026-12-06)
Historical SHA `38a59cadf6383854ef16357e4f7466f22f078f3e`. [Radar F2 run 47619265679/job 145986397608](https://github.com/alimbetov/RM/actions/runs/47619265679/job/145986397608), artifact [15974563811](https://github.com/alimbetov/RM/actions/runs/47619265679/artifacts/15974563811), independently computed SHA-256 `5c07f47e3ce9ec15b6ef506d2d9f1102aaa1ee1d5d30da940cbeb86d9ea20097`, runner exact SHA. Actual JUnit performance 3/3, calendar concurrency 5/5, projection unit 3/3, projection PG 4/5 (1 error in managedShadowParityUsesLiveReportingScope). Crash before91/after92/retry0 markers present. Existing authoritative workload 100k: 9000+9000 command samples, p95 2.604/2.661ms, degradation 2.196%; 2634 mixed reads p95 8.210ms. These are NOT active indexed projection measurements. Calendar PG run 47619265782/job 145986398110 SUCCESS, artifact 15975116863 SHA-256 `670fdb99a182ed6d78a98c4b3bebe4faee08604730cd6eb1e2e964daa6c35c1a`, verified 15/15. Other independently hashed JUnit archives: Timing 12/12 (15975225966), Radar concurrency 11/11 (15975235809), Completion 10/10 (15974688137). No skips/failures/errors in those classes. Exact-SHA overall pending at inspection.
Finding R2Q-F01: fixture calls completeEarly using former manager after staff transferred to supervisor, violating direct-report creation admission; actual TASK_REPORTING_SCOPE_DENIED from TaskService.requireRecipient, not SQL mismatch. Move completion before transfer (original creator retained), assert supervisor indexed shadow empty before transfer, assert former manager creation denied after transfer and no task persisted, keep positive transfer and detach parity and existing coverage-failure assertions. No production authorization, query, writer, migration or thresholds changed; preserve five named projection tests. Fresh exact SHA execution required. No new AUDITED promotion. R3 incremental writer remains gated by R2-Q; keep canonical recomputation and no read activation.

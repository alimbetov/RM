# RM-FAS-RADAR-R1 — calendar cutoff consistency

Source baseline: 2c4017e5912ac706f6900e90558e551985a68ccf. Scope: TASK-owned Radar read APIs; no new domain or public routes.

FE-RAD-001 — confirmed source defect, NEEDS_REWORK pending execution. Both transport calendar methods normalized the filter before admission using one Clock sample, then the common scoped service sampled again. At month rollover with a default month and a continuation coordinate the synthetic cursor could mismatch the applied filter and fail despite a valid coordinate for the first sample. The common service now binds transport coordinates after admission to its single normalized filter and cutoff. No change to explicit internal cursor verification, scope, SQL, HTTP shapes or production flags. Live pagination remains live, not a snapshot; clients should repeat explicit applied dateFrom/dateTo across requests.

Regression source: extend existing f11DefaultMonthAndFreshTimingOnLivePages (existing 15-case workflow manifest unchanged) with a deterministic two-value Clock and actual owner authorization, transactions and database query for personal and managed adapters. Verify one sample, applied month, item identity and overdue classification. Existing native HTTP calendar/overdue journey in IamNativeHttpQualificationTest already covers explicit-range continuation, role denial and no-store. Dedicated rollover HTTP execution and exact-SHA results not asserted. Remaining review: timing detail, CRM link, manager list/detail/history, overdue lifecycle, role/revocation, PostgreSQL performance and OpenAPI reconciliation. Do not promote either controller to AUDITED until required evidence is complete.

Tests executed by this change author: none (connector source edit only). No CI or production admission claim.

## R1.2 — native lifecycle and typed conflicts

Baseline 87cb5f666b6e4a884439494f7db660429733d73d. FE-RAD-002 NEEDS_REWORK pending exact-SHA execution. Four expected state conflicts now use TaskConflictException and existing RFC 9457 409 handler instead of generic 500. Affected command methods marked NEEDS_REWORK. No route, schema, permission or production flag changes.

Extended existing suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions native journey with invalid transition/archive, start/block/resume, future/past reschedule and exact replay, personal/managed Calendar and Overdue version agreement, timing and completion, terminal reschedule/cancel denials, persisted due/version/event count and no-effect snapshots. Existing recovery retained. Source test additions only, not executed. Positive cancellation/archive, hierarchy and revocation reads, manager details/history, reviewed OpenAPI and performance remain open.

## R1.3 — scoped visibility and recovery

Baseline 0cd71bc19471f7ffc1799b31d8095160ac42ae40. FE-RAD-003: point timing returned generic 400 when scoped SELECT returned no rows; align with existing task access contract (403 for absent/inaccessible, 500 for impossible multiple rows). No permission expansion; creator/assignee personal scope and independent hierarchical management scope remain. Timing marked NEEDS_REWORK; personal overdue and managed overdue/list/detail/history SOURCE_REVIEWED after source inspection (not execution/admission).

Extend existing calendar manager-transfer and permission tests: old manager history denied, personal timing absent/inaccessible identical, TASK_READ revoke blocks managed calendar/list/detail/history. Extend existing native recovery journey with same-session TASK_READ revoke/grant, missing timing 403, manager detail/history and employee denial, positive archive and cancel with SQL check, suspension denial, queued signal disappearance, reassignment signal/version and prior assignee denial. No new test methods, routes, schema or flags. Tests not executed by connector; exact-SHA proof and static OpenAPI remain open.

## R1.4 — reviewed REST contract

Baseline a16295cc03938f74ac84138c6d5f1068f9798049. FE-RAD-004: reviewed task OpenAPI had only five routes, stale timing error semantics and incomplete pagination documentation. Add four existing management/link GETs and seven existing task commands; align 403/409, DTO fields, nullability, scope, cursor names, live pagination and date boundaries. No new HTTP routes or runtime DTO changes. Existing CRM link absence remains 400. CRM link SOURCE_REVIEWED; extend existing native CRM follow-up journey to verify same-session CRM_READ revocation denies link while TASK_READ timing remains accessible; restore permission. Static JSON parsed and added routes checked against frozen registry during edit. Java compilation, runtime export/reconciliation, PostgreSQL and exact-SHA checks not executed. FE-RAD-004 pending qualification. Frontend must preserve integer precision for magnitudeMicros/versions and distinguish task state from timeliness. No production admission.

## R1.5 — RM-FAS-FINAL qualification checkpoint

Scope frozen: nine existing read operations and seven shared lifecycle commands. Inspected SHA 4de51265350169ee1013c8c0fcae6e208cf02c77 had 24 queued push runs; exact-SHA 47264091956, domain PG 47264091952, calendar PG 47264091944. No terminal evidence accepted. Existing R0.1C3 overdue performance is manual-only; require measured proof on exact candidate without changing trigger or thresholds.

Add runtime MVC/OpenAPI reflection parity to existing exportCompleteNativeOpenApiStructuralContract: 16 documented operations, handler request/response top-level record and array fields, parameter inventory, reviewed export status, 403/409 media. No new test case name, route, DTO, schema or product feature. Test not executed. Next: verify actual native journey, projection, concurrency, performance and exact-SHA evidence. No AUDITED promotion; frontend QUALIFICATION_PENDING; production unchanged.

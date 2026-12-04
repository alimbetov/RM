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

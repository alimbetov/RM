# RM-FAS-TASKS-FINAL.2 — Native HTTP lifecycle evidence candidate

Parent: 0e4293e9df3f1ac96783cba40b358e25f757061d. No new routes or production code; all changes extend the existing native HTTP journey suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions. No AUDITED promotion.

| Operation | Candidate evidence |
|---|---|
| POST tasks | existing successful creation/replay, added changed-payload and employee denial with invariant check |
| GET tasks | creator and assignee list, state filter, page bound, separate tenant empty |
| GET tasks/{id} | creator/assignee read, former assignee and foreign tenant denied |
| GET tasks/{id}/history | CREATED and ASSIGNED history, limit, former assignee and foreign tenant denied |
| GET tasks/manager/queue | empty, queued task, cursor after task, claimed empty, limit and employee denial |
| PUT tasks/{id}/assignee | ordinary assignment, replay, no-change, payload mismatch, employee denial, former assignee denial with both stale/current versions |
| PUT tasks/{id}/due-at | existing reschedule, replay, terminal conflict and FINAL.1 no-change |
| POST start/block/resume/complete/cancel/archive | existing native lifecycle, invalid transition, timing and SQL evidence; explicit foreign start and former-assignee denial added |

Cross-tenant test uses same authenticated owner with actual Task grants in second tenant, not an unadmitted foreign caller. Existing reporting-line transfer checks remain. Invariant snapshots cover rejected commands and replay. Existing service concurrency and historical Radar acceptance do not imply current HTTP qualification.

Remaining: exact-SHA test execution, per-operation artifact review, broader per-command negative/replay matrix, full queue multi-page and hierarchical peer-manager HTTP evidence, CRM/recovery/controller closure. No shared FAS register change. No schema changes, no new test count.

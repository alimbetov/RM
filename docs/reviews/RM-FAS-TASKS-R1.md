# RM-FAS-TASKS-R1 — Source audit and execution authorization

Audit baseline: 9961ece31c9d125d47c637784852cfd979acaa22; patch parent: bbd466fba0f15a8a8d3fdc45945e39c5e92de19b.
Scope: existing MVP only. No production admission or AUDITED promotion.

## Findings
- TASK-FAS-01 (P0): TaskService.move checked receipt/CAS before current assignee. A former assignee with TASK_EXECUTE could distinguish stale from current versions. Patch authorizes the locked current assignee before receipt or version checks; t06 extends the existing service regression with stale/current keyed starts. Runtime qualification pending.
- TASK-FAS-02 (P1): assignInternal and reschedule return successfully on same-value no-ops without recording a receipt. Confirm intended request-key reservation contract and add same-key changed-payload and post-change retry qualification before choosing a schema or behavior change.
- TASK-FAS-03 (P0 evidence): 29 operations across TaskController (13), TaskCrmController (3), TaskManagementController (5), TaskReadModelController (4), TaskResponsibilityController (4). Native Tasks OpenAPI fragment contains 15 operations; reconcile the remaining 14 against the aggregate exported contract, not merely this fragment.
- TASK-FAS-04 (P0 evidence): Tasks remains Pending in shared FAS register; preserve existing historical Radar acceptance. Build operation-specific native HTTP, PostgreSQL and cross-domain evidence for all remaining routes; require fresh actor admission, error contracts and no partial writes.
- TASK-FAS-05 (P0 evidence): validate CRM cancellation/reconciliation and IAM offboarding, recovery and rehire end to end, including concurrent command/replay and hierarchy changes.

## Historical execution
At audit baseline, RM TASK R2 Service Qualification run 47375227032 succeeded: task-h2 job 145188423539 (39 passes, 19 expected DB skips), task-postgresql job 145188423890 (58 passes, zero skips). TASK R32A populated upgrade and R32B T00 PostgreSQL contract workflows also succeeded. Domain Security/PostgreSQL was in progress and development/exact-SHA admission was cancelled at observation. These are not execution results for this patch.

## Admission
Re-run task service H2/PG and native HTTP/PostgreSQL on the patch SHA; inspect test reports and artifact provenance. No shared register changes or AUDITED assertions in this increment.


## GAZ FINAL.09Q — Actual first batch acceptance

See [RM-FAS-TASKS-FINAL.8](RM-FAS-TASKS-FINAL.8.md). Actual execution SHA `8881be16dce88f8dabfa5cb0b7187fca91cf7255`: seven bounded operations admitted, 12/29 Tasks in canonical FAS. TASK-FAS-01/02 repair evidence accepted for bounded start, ordinary assignment and due-date commands; remaining transitions and other owner journeys not implicitly admitted. No full controller or BSR closure. Production HOLD.


## GAZ FINAL.09R–10Q

[Actual lifecycle/CRM batch](RM-FAS-TASKS-FINAL.9.md), execution SHA `a2bb34ce3d0111b63214602d0f52324b1217d28b`: +9 operations, Tasks 21/29, Canonical 98. Bounded FE-RAD-002 lifecycle and TASK-FAS-05 CRM evidence accepted; controller/BSR-wide acceptance pending. Remaining eight responsibility/management/read operations. Production HOLD.

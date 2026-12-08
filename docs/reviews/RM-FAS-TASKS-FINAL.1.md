# RM-FAS-TASKS-FINAL.1 — Keyed command no-op admission

Parent: ce90ded6c1169862739ce7fb2429ee4e29e499c7. Existing MVP, no new routes or schema. TASK-FAS-01 code retained; its original SHA 5db0d37e did not yet have completed Task Service CI when inspected; integration/admission runs were cancelled.

TASK-FAS-02: reject fresh keyed no-op assignment/reschedule with TASK_NO_CHANGE (HTTP 409). Existing successful command replay retains committed-version/supersession semantics; legacy unkeyed no-op unchanged. Rejected requests do not reserve a key. Deliberate narrowing of previously undocumented keyed no-op success, not a durable no-op receipt implementation. No synthetic lifecycle events, version increments or migration.

Extended t16 and t23 service tests and native HTTP due-date test with repeated 409 and SQL invariant check. OpenAPI due-at description/error and task specs updated. Assignment HTTP proof and aggregate contract reconciliation remain open. No runtime execution or AUDITED claim.

Next: exact-SHA H2/PG and native HTTP acceptance; FINAL.2 operation matrix, CRM and IAM recovery evidence. Shared FAS register not modified.

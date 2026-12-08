# RM-FAS-TASKS-FINAL.6 — Transactional concurrency and independent JVM recovery

Original review parent: be2c9ca59ee791bbd816a0a2e12dfd5082c9c4dd. Integration parent: 2b21d2f86d7db462ffa238fb2886e11e2fb758d8. Existing MVP; test/CI-only changes, no schema or production changes.

- Extend t04 PostgreSQL: concurrent same-key same-task start returns the same task twice with one event; same actor/key across two tasks has one winner and one typed replay conflict, one receipt, one version increment.
- Extend threeOwnerInsertFamiliesAndRollback: independent process with real Spring service, signed actor, PostgreSQL, enabled timing projection; run beforeCommit halt(91), afterCommit halt(92) with the same input, and normal retry in a third JVM. Before halt assert task, event, receipt and projection inside the transaction; parent compares complete scoped SQL snapshots pre/post. Verify no state change on pre-commit crash; after commit exactly one due-date event and projection version 1; third JVM replay and changed-payload denial do not change any row; compare canonical timing parity.
- Existing t26/t34 rollback for CRM follow-up/reconciliation, source/create race, recovery and calendar concurrency retained. No claim that all command families have independent JVM proof.
- Radar F2 PostgreSQL workflow retains exact inventory (5 projection methods, 3 structural methods), adds boundary marker evidence check and child logs artifact. Task service inventory remains 58. Existing gates unchanged.
- Remaining: run exact SHA and inspect logs/SQL test evidence; independent JVM proof for creation/link, source reconciliation and owner recovery still open; lock-order coverage review and all-operation admission separate. No AUDITED promotion; no shared register edits.


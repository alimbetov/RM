# FINAL.2-Q2.7.2 — Integrated failure recovery and transactional invariants

Baseline 70d9dab238f467251d1f1798c06ea732df5a1731; push CI not reported at initial inspection. Extend existing Native HTTP journeys; production HOLD.

PostgreSQL independent business snapshot: deterministic sorted row fingerprints for tenant-local CRM/Tasks or Sales/Inventory/Returns and IAM membership, invitation, rehire, RBAC and warehouse scope records. Snapshots compare full row digests plus row cardinality, not merely status/count. No raw payloads or credentials included in assertion output. Session last-activity and unrelated global lock buckets excluded. H2 preserves ordinary HTTP expectations; snapshot/fault paths explicitly PostgreSQL-only.

New scoped AFTER INSERT faults:
1. crm.task_crm_followup: trigger checks task plus task event already exist in the current transaction, then aborts. Compare post-rollback snapshot, retry same HTTP body/key, check unique link, then exact replay and changed-payload conflict.
2. crm.sales_return_posting: trigger checks linked inventory movement already exists, then aborts. Compare return, inventory, handover, order and canonical-fact state; retry same body/key; verify one posting and no second credit on replay.

Fault must be observed in the exception cause chain, not merely inferred from a 500. Trigger names unique and cleanup in finally. Both native filter and service exceptions are exercised through real MockMvc; an unhandled DB failure can propagate as a servlet exception in the test harness. This does not prove a standardized production HTTP 500 for every DB failure.

Snapshot comparisons added for wrong-price/missing-CSRF checkout, recovery of available assignee, unauthorized handover after rehire, handover in reverse-pick state, unauthorized return reception, exact checkout/handover/posting replay. Premature rehire is checked against the complete business snapshot. A real second enterprise with the same owner and separately assigned CRM permissions rejects read and completion of the first enterprise's interaction with typed 404; both tenants' snapshots remain unchanged. Existing ordered PostgreSQL races and independent JVM crash/retry tests remain intact. No new JVM crash experiment, service workflow, migration or dependencies. Local compile/runtime not executed; exact-SHA verification required.

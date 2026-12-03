# FINAL.2-Q2.2/Q2.3 — pickup receipt collisions and Native HTTP recovery/rehire

Baseline cce71d2f64848332e27284cac63e3326789da951. Q2.1 exact SHA 50 successful, one skipped.

Existing unique pickup credential and handover keys remain the arbiter across different orders. DuplicateKeyException at the two INSERT sites becomes an existing typed conflict and exits the transaction. No SQL continuation or receipt replay after a failed statement. Other uniqueness collisions at those inserts also fail closed with the same conflict; no new constraint, stripe or schema. Real PG tests cover distinct orders, winner commit/rollback, preserved previous proof and inventory, exact single receipt, successful new-key handover. Preparation receipt remains separately qualified by Q2.1.

Native HTTP READY and REVERSE lifecycle tests use explicitly held outer PG transactions around actual MockMvc security/controller/service calls. Verify pg_blocking_pids, recovery rollback -> rehire denied, committed recovery -> rehire admitted, exact invitation replay, no restored grants/scopes. H2 keeps same-key concurrent HTTP coverage. Different-order handover/issue tests are service-level, not HTTP. Offboard vs assignment/scope revocation vs picking and reverse commit ordering remain follow-up. Runtime qualification pending; production HOLD.

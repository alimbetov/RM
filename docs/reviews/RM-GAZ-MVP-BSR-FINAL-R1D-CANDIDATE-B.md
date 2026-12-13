# R1D Candidate B — deterministic transaction pairs (not admitted)

Parent 740fe26f01e93de2278dc1dbb4d36ee3b0fad765; RQ5 parent is still under qualification. Adds six ordered schedules to existing PostgreSQL-only methods, no new @Test method, production code, workflow or migration. Test-only PgOrderedRace captures transaction session IDs on transaction-bound JDBC connections and requires the exact pg_blocking_pids edge before releasing the first transaction. Both futures have bounded waits; second failure is returned for explicit assertions. 

- Existing postgresCommittedStorefrontPauseBlocksNewCheckoutWithoutPartialOrder: pause-first denies checkout; checkout-first preserves one order and price; subsequent new checkout denied in both cases.
- Existing postgresAdmittedSellerCommandCompletesBeforePermissionRevoke: retains old pause/revoke case; adds offer publication and permission revoke in both orders; verifies persisted offer state/version, publication audit count and subsequent denial.
- Existing postgresReceiptWinsThenArchiveDetectsCommittedStock: retains old receipt case; adds both stocktake-start/archive orders on a real initialized zero-stock position; checks no unintended balance/movement changes, exact open header/line counts and catalog state.

Candidate A changes preserved. Java compilation and PG execution not performed here. Existing price-vs-checkout ordered race, full header snapshot, remaining workspace/HTTP/signed variants and independent per-variant admission remain open. Synthetic actor fixtures are not external OIDC qualification. No BSR/FAS promotion. Do not move base_dev before current RQ5 result is reviewed. Canonical method inventory expected unchanged, subject to actual runner.

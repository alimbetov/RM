# F2R.2A — Regression rollback and inactive projection foundation

Rollback restores TaskCalendarQueryService and TaskTimingEngine exactly from 149bc5df; reference EXPLAIN diagnostics and parity tests retained. Prior baseline itself missed command budget (13.791%); candidate-first regressed to mixed read p95 313.763ms and command degradation ~21.19%. Cross-run evidence is not causal proof. No test threshold change.

F2H foundation introduces package-private immutable structural projection value and tests only. No table, writer, Spring bean, route activation or changes to command/read SQL. Structural VALID is independent of cutoff, future completion becomes AFTER_CUTOFF at read; scope binds tenant/task/generation/source version/policy. This is not authorization or evidence provenance by itself.

Next: extract shared structural SQL once with exact parity; audit all task_event writers and grants, design populated migration and owner atomic writer, backfill/coverage fencing, indexed read and controlled admission per existing F2H design. No implicit fallback omission. Performance not resolved by foundation. Production HOLD.

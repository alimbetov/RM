# RM-RADAR-R0.1F2R.1 — Candidate-first terminal history

Baseline 149bc5df: F213 command degradation 13.791%, budget 10%, mixed read p95 118.521 ms. No observed lock waits in sampling; SQL work is a hypothesis, not proven root cause.

PostgreSQL non-simple calendar query now materializes tenant/actor/state/perspective candidates before terminal aggregation. DUE range/undated/keyset are necessary candidate predicates; COMPLETED requires terminal state. History joins candidates on tenant+task; all terminal events for each candidate are retained, including conflicts outside selected dates. Completion evidence, timing classification, outer membership and keyset/limit semantics unchanged. One statement, same snapshot, same IAM and page enrichment. H2 and full reference SQL unchanged. No indexes, migrations, command changes, cache, test budget or workload changes.

Qualification: existing independent full relation and oracle, expanded perspective/status/keyset comparisons and reference EXPLAIN JSON for completed pages at 1k/10k/100k. Require full F2 and exact-SHA evidence, including mixed overlap, read p95 <=200 ms and command degradation <=10%. No performance claim before live qualification. Production HOLD.

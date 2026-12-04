# RM-FAS-TASKS-FINAL.5 — Management scope, calendar and overdue evidence

Parent: fdf0334bde8f0e8d52f6d01e9eb55cb52eb496e4. Existing MVP; no production code, schema, SLA or route changes.

Source review: manager list/detail/history and manager calendar use the same canonical TaskTimingEngine.calendarVisibility(true) predicate (assignee OR creator OR effective direct reporting line). Manager list applies tenant and scope before filters and SQL LIMIT/OFFSET. Manager history joins scope and immutable event rows in one statement. Manager calendar/overdue use keyset queries; no conversion of offset list contract to cursor. Existing read-model and timing qualification retained.

Candidate HTTP evidence: filtered Manager List, half-open due bounds, offset, invalid limits/range, employee denial and SQL invariants; detail/history with limit and denial. Existing paired OIDC-service creation plus actual native manager reads before and after reporting-line transfer now verifies list/detail/history against a task not created by the native owner. Creator access remains independent. OIDC service evidence is not OIDC HTTP evidence.

Candidate PostgreSQL evidence: extend f205 with hierarchy transfer in both reader/writer orders, actual pg_blocking_pids edge, list/calendar convergence, post-transfer detail/history, creator-retained scope, reverse transfer denial, unchanged task/event ledger. Existing 5 method inventory retained.

Evidence reconciliation: existing shared register lists five historical Radar AUDITED operations at 42e9ffc63255b865632f069893fb719ee7780d46 (personal calendar, manager calendar, personal timing, managed detail/history). Historical PG integration 47294028455 / 144909061493 and calendar PG 47294028356 / 144909055829 remain provenance, not acceptance for this candidate. Existing calendar concurrency 5 methods, performance 3 workloads (1k/10k/100k), warm and mixed read p95 <=200 ms and mixed command degradation <=10% unchanged. Personal/manager overdue and manager list still require operation-specific acceptance, Radar C3 separate. No shared register changes.

Remaining: exact-SHA H2/PG/HTTP execution, performance metrics/artifact provenance and bounded acceptance, broader peer-manager native HTTP and negative matrix; no AUDITED promotion.

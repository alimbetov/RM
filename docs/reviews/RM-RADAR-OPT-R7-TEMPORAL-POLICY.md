# RM-RADAR-OPT-R7 — temporal working-set policy
Status: PROPOSED / NOT ACTIVATED. Independent of R6 recovery.

## Contract
- Calendar already defaults to current local month, max 93 days per query and limit 100; no new API cutoff in R6.
- Proposed operational completion window: rolling 12 calendar months measured at a tenant-approved timezone from a fixed observation instant (not creation date). Exact boundary inclusive; future/unknown/invalid terminal evidence never silently removed.
- OPEN, IN_PROGRESS, BLOCKED, QUEUED stay operational regardless of age or due date; overdue and undated work remains discoverable. COMPLETED/CANCELLED/ARCHIVED may become historical only on valid terminal evidence and after lifecycle reconciliation. Archive state alone is not proof of age.
- Historical queries must remain authorized by live tenant/RBAC/object scope, retain explicit historical date filters/keyset pagination and return the same evidence; no data deletion or event truncation. Do not alter canonical row IDs, CRM linkage, event uniqueness, version/FK or reconciliation semantics.
- Retention, legal holds, tenant timezone and historical access must be agreed before physical movement. Canonical source and authoritative read remain unchanged until separately qualified.

## Independent acceptance
1. Add temporal fixture spanning five years, at least 100k tasks, old unresolved/undated/overdue tasks, recent completion of old-created tasks, missing/invalid evidence and boundary cases (leap years, DST). Compare canonical results exactly, including IDs, evidence and ordering, to any proposed hot/historical union.
2. Measure actual working-set size, indexes, shared blocks, WAL, p95/p99 and writes at 100k/1m/5m scale. Compare identical offered load; keep canonical uncapped 100k at 10% mandatory on push; preserve full indexed uncapped 100k at 15% for manual capacity qualification before indexed production activation (owner-approved separation 2026-12-07).
3. Review partitioning constraints: PostgreSQL unique/primary keys and referencing FKs require a compatible partition key strategy. No repartitioning or movement of canonical tasks/event ledger until populated migration, rollback, replay, lifecycle/security and evidence tests pass.
4. Qualify hot/historical boundary movement under concurrent completion, reassign/revoke, backfill, restart and replay; no missing or duplicated data. Require exact-SHA evidence in FAS before activation.

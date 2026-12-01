# RM CI recovery — 2026-12-01

## Incident

Affected base_dev SHA: `c12b42877dc56e0b70a2311ccbf2c906f2b3a634`.

- Workflow RM Intelligence A1 PostgreSQL Source Schema, run 46583262594, attempt 1: populated-seal-upgrade (job 142422830349) failed resolving poi-ooxml:6.0.0 and bcprov-jdk18on:1.83 at Maven preflight after baseline population. No failing upgrade assertion was observed.
- Attempt 2: populated-seal-upgrade job 142435425682 passed; source-schema was carried forward (job 142435428547, execution interval 05:30:35–05:32:08 UTC, from attempt 1). Fresh populated job started 05:59:59 UTC.
- Exact-SHA job 142457704911 and development-admission job 142457719144 rejected the mixed-attempt evidence with PARTIAL_RERUN_NOT_ADMITTED.
- H2, PostgreSQL regression, PII, source schema and QR regression were successful on the affected SHA. H2: 1372 reported, 491 skipped, zero failures/errors. PostgreSQL: 1372 reported, 26 skipped, zero failures/errors.

## Recovery

The existing admission checks are correct: a new job ID alone does not prove fresh execution. Preserve attempt identity, original job set, execution interval, artifact digest, exact SHA and branch fences. Do not bypass them or reuse evidence from the preceding SHA.

Preferred same-SHA recovery: re-run **all jobs** of the failed source workflow, not only failed jobs. For this incident the full rerun command is:

```sh
gh run rerun 46583262594 --repo alimbetov/RM
```

After a complete successful attempt, re-run both dependent admission jobs, provided base_dev still points to the affected SHA. If a full workflow rerun is unavailable, a new documentation-only commit on base_dev triggers fresh push qualification. This recovery record is that new commit; no application code, migrations, Maven versions, workflows, or admission checks change. All required evidence must be collected again on the new SHA. Never mark the new SHA GREEN based on the prior results.

## Status

Recovery requested by fresh push. New exact-SHA qualification pending. Production remains HOLD. No new feature work in this increment.

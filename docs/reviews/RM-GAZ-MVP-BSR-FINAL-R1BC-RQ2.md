# RM-GAZ-MVP-BSR-FINAL-R1BC-RQ2 — compilation and historical dependency recovery

Observed SHA `111628ee08805b9b8bb5ebca40ba5931df056d98`: 27 push workflows, 2 success, 25 failure. Checked failing job logs in every failed workflow: 23 contain the same testCompile error at TaskServiceQualificationTest.java:2638 (generic inference bounds String/Object vs Instant); CRM R1.2 and SALES 08.4 historical preflights separately failed HTTP 429 on Boot 4.1.3 parent. The Inventory historical preflight progressed to candidate test compilation, so the previous historical cache fallback removed the observed original failure point; full upgrade not qualified.

## Changes
- Explicit `Instant persistedCapturedAt` from the independent JdbcTemplate query; assert non-null, then exact equality. No tolerance, timestamp truncation, test skip or production-code change. The prior persisted receipt fix and exact full snapshot replay assertion remain intact.
- CRM and SALES historical workflows: reuse candidate V3 Maven dependency key and read-only V3/V2 fallback as already implemented for Inventory and Tasks. Historical pinned commits (ddd1b7c0 and 711c4c23), preflight, actual SQL comparisons, test execution and artifact requirements unchanged. Verified historical and current POM parent versions all 4.1.3. Update workflow reviewed blob registry. No cache publisher or prior test evidence reuse.

## Qualification
Full Java compilation and actual PG/H2 not performed locally; CI must validate successor. No business admission. BSR 0/59, FAS106 unchanged, Feature Freeze active, production HOLD. Required fresh Tasks 60/60 PG, H2 40 PASS/20 expected skips, onboarding 16/16, both-order snapshot replay, historical Inventory/CRM/Sales/Tasks upgrades and frontend runtime at frozen admission SHA. A testCompile failure is not a runtime business failure or PASS.

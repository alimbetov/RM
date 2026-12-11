# RM-GAZ-CI-PERF-FINAL-A — independent recovery acceptance and atomic telemetry integration

## Accepted baseline (historical exact SHA only)

SHA f17335c376194b0c861ff398d13edb110c4404ea; push workflows 25/25 success, PR workflows 2/2 success; Domain run 48708887699, Exact-SHA run 48708887809, Development run 48708887784. QA-01B PASS, development PASS, management PASS, business/production HOLD. 12 mandatory gates, 4098 executions / 3390 passed / 708 skipped / 0 errors / 0 failures. Full push creation to Exact-SHA completion 18m06s versus earlier accepted 24m34s (observed, not causal attribution). Radar operational R6 5.262% command degradation / 10% budget.

Independent local verification: SHA-256 and CRC of six ZIPs (aggregate 16486355600, pg-1 16485861569, pg-2 16485486612, pg-3 16486385051, exact manifest 16486117241, prior serial 16392414823). All 377 shard seal members, 378 aggregate seal members and 364/364 Surefire byte matches; source artifact IDs and digests bound to run/attempt; 1731/1731 identity/outcome parity and 5/5 native JSON parity against prior serial f1995339aa3a5a69f0e6e0e2291d380ee5f30434. Exact manifest reports 12 gates, no evidence errors. Other mandatory archives not independently downloaded in this review. FAS 106 unchanged.

## Dependency inventory

Inspected all 45 workflow YAML files at baseline SHA: 43 invoke Maven or its producer scripts; 2 non-Maven (CI Impact Shadow and Development Admission). Runtime V2 already used by Domain and MVP; remaining 41 Maven workflows contain legacy setup-java Maven caching, 79 static cache declarations (not job execution count). Five workflows still have Maven clean commands: EVT IE06, IAM seller, intelligence targeted, seller edit, W3-Q1 (nine textual invocations). Some workflows check out historical migration sources; therefore a blanket current-POM cache migration is unsafe. Keep baseline V2 key and publisher unchanged. Global consumer conversion, offline test-runtime dependency closure and cold-cache recovery remain open. No workflow change in this telemetry commit.

## Twelve-file atomic telemetry candidate

Six Python scripts/tests: method profiler (10 tests), runner profiler (12 tests), parity verifier (8 tests). Reconstructed against exact baseline Git blob hashes; local 30/30 tests passed, candidate Python blob IDs matched local bytes. The parity CLI was replayed on original historical serial and accepted latest aggregate archives: 1731/1731 identities/outcomes and five native JSON contracts equal. Advisory only, never admission or reuse.

Six Java test-source files: helper plus five instrumentation sites files, 21 inserted lines across existing classes, all original non-telemetry lines preserved exactly. Four worker types (QR handover, scheduler activation/compute/phase); monotonic main-to-context, context startup and QR main-to-ready markers, no raw log or credential relay. Standalone javac smoke with real child Runtime.halt(86) passed. Full Maven compile and actual integrated child telemetry still pending. Main-to-context is not total JVM startup, and Spring context startup does not isolate Liquibase/Hibernate costs. No production changes, altered workload, test identity, threshold, timeout, or crash semantics. The existing Exact-SHA Python discovery will execute all new tests.

## Closure fence

Fresh successor push and PR CI, raw archive parity and actual child telemetry required. Stability criterion remains three consecutive clean cycles; currently 1/3 in the recovery sequence (baseline only), successor not yet qualified. CI target 10–15 minutes remains unmet. No automatic release, no partial rerun admission, no FAS promotion. Feature Freeze ACTIVE; Production HOLD. Once stable, move remaining nonblocking runtime improvements to separate backlog and prioritize UAT.

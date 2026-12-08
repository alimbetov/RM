# RM-FAS-EVT-FINAL.Q — Integrated qualification and evidence recovery

Current parent cf2c93882c532b00a189ef1ee372eb0a09677122. Source-only changes to evidence workflow; no business behavior, routes, schema, timeout or admission relaxation.

## Observed execution
At observation, dedicated runs 47377469832 (FINAL.2), 47377885745 (.3), 47378163406 (.4), 47378493060 (.5), 47378970647 (.6) each had both preview and populated-upgrade jobs queued. Exact-SHA, Domain Security and Development Admission for those five commits cancelled. Latest FINAL.6 run had zero artifacts. At observed head be2c9ca59ee791bbd816a0a2e12dfd5082c9c4dd, Exact-SHA 47379329187 and Domain Security 47379329378 queued. No new compiler output, PASS or FAIL evidence. No runner capacity root cause established. Do not rerun queued jobs or cancel unrelated parallel jobs; no workflow dispatch/cancel capability established. Local environment has Java 21 but no Maven/PostgreSQL/checkout.

## Evidence hardening
Existing 68 source methods now must exactly equal manifest and XML testcase set. Require all 16 named pure methods plus existing Reporting HTTP case; zero skips/errors/failures, per-case crash markers remain. Persist run ID, attempt, SHA and individual XML SHA-256 only after verifier succeeds. Preview artifact attempt-qualified; missing artifact error; populated upgrade retains both actual XML cases and adds analogous manifest. Artifact hashes are not proof of execution until actual job success and artifact verification. No new business tests, no gate waiver.

## Remaining Q
Q.1 compilation not observed; Q.2 68 mandatory methods static only; Q.3 five crash scenarios/12 marker occurrences planned; Q.4 two upgrade phases pending; Q.5 four Reporting routes static reconciliation only, real HTTP case pending; Q.6 exact-SHA pending; Q.7 no new AUDITED (historic 48/48 and Reporting accepted rows remain scoped).
Q.8 blockers: historical Sales inbox visibility after rehire; admitted source coverage/verified deadlines; ACTIVE/stop, actual bounded in-app worker and mock outcome semantics, schedule/clock/occurrence/retry and history; G1 IE-08 then narrow G2 rule/inbox APIs, DTO/CSRF/Origin/OpenAPI, owner deep links; I1 acceptance. Existing source contracts and production HOLD unchanged. No new external provider or generic Scheduler integration. Do not mark FRONTEND READY until required selected MVP scope passes.

## Q-RQ actual integrated evidence

At `d8cfac83bc8cdf4a37ea104f3ed1b8a7978ed395` the full PostgreSQL regression [47423029673 / 145356244688](https://github.com/alimbetov/RM/actions/runs/47423029673/job/145356244688) attempt 1 executed AuthorizedPlacedPreviewQualificationTest 68/68, zero skips/errors/failures, 113.4 s. Domain Security PG also 68/68, 123.1 s, integrated lifecycle named gate successful. [artifact 15891157264](https://github.com/alimbetov/RM/actions/runs/47423029673/artifacts/15891157264) SHA-256 `abaf1f1af67ffe12c056b625e74a8e1690fdb34f18669d6ca1613d2c7298e881`. No dedicated EVT preview/populated 0294 push workflow returned for this SHA; do not treat full class total as dedicated artifact/upgrade acceptance. Existing residual Q.8 and release HOLD retained. No new route/controller promotion.

# RM-GAZ-MVP-BSR-FINAL-R1BC-RQ3 — reviewed exact test inventory expansion

Observed SHA `ae11e1014bff7389985bd71a095031b7e2525994`: 24/26 workflows PASS, 2 FAIL. Tasks service independent PG 60/60 zero skips, H2 40 PASS/20 expected skips, both new named BSR methods verified in Surefire (PG artifact 16674180779; H2 16673877667). Onboarding 16/16 PASS in actual pg-3 job 151060950612; concurrent winner/loser oracle passed. Historical Tasks, Inventory, CRM, Sales 4/4 workflows PASS. Source Java compiles. No canonical admission: Exact-SHA manifest artifact 16674525571 actually workflowGate=FAIL despite workflow conclusion success.

## Strict inventory delta
Downloaded and CRC-checked same-SHA shard archives, parsed every XML testcase including identity, outcome and multiplicity; no failures/errors/flaky/rerun entries. pg-1 artifact 16674416541 SHA256 777bfd4373d6868947df4b0abadbb2e88972d75a8a19f4d7010a736b352fbf8b: 147/147.
pg-2 artifact 16674441254 SHA256 ba421ca3b7efa5211c5028aa314238406f0113e72632e71ce54c38d7afff2e4e: 730 PASS/6 skip.
pg-3 diagnostic artifact 16673533737 SHA256 8c383a022df2c19ce7226cf74a187cb321c67aa3b4aff68041a061eccfa8545e: 822 PASS/34 skip. Diagnostic not admitted.
Remove exactly two identities (each once, pass):
- kz.rm.tasks.TaskServiceQualificationTest#bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources
- kz.rm.tasks.TaskServiceQualificationTest#bsrTask02RealCancellationAndFollowupBothCommitOrdersPg
Then pg-3 digest EXACTLY equals old 1341a0b06239d51fe61a37d13c23924e0db0acba6e1880e7bf25bd58a05cfe65 (854 executions); union digest EXACTLY equals old f182994d97949e5798c58accdf269c9820d92ebd3df8b8433bb0f1a4fa6dc6b4 (1737 executions). Thus no prior identity/outcome/multiplicity changes. Shard assignment, old historical reference metadata, skip count and full identity checks unchanged. New expected pg-3 856/822/34 digest a4316f479d5f6e348cfa4b089b64673e5645327f753686da11264f056b95a9a3; union 182 suites/1739 executions/1699 pass/40 skip digest 1bb1e8ad3cbd55d49bf4d74595c01d3dc2e69ffc728ed4ed45355292db6540f4. No diagnostic-to-canonical promotion. Fresh successor seal and full admission required.

## Currency
CUR-R2C revoke historical preflight failed Maven Central 429 on Boot 4.1.3. All three pinned historical POMs verified same parent version. Apply already-proven candidate dependency cache read-only fallback uniformly across all three historical currency jobs. Preserve historical refs, actual migration tests, role SQL, target SHA and artifact obligations; update workflow blob review. No new features, no production code or schema changes.
## Admission
Candidate only. BSR 0/59; FAS106 unchanged; Feature Freeze active; production HOLD. Fresh canonical PG seal, actual clean exact-SHA manifest, Currency 4/4 jobs, browser and semantic variant review remain required.

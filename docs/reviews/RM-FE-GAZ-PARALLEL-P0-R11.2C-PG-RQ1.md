# R11.2C-PG-RQ1 — reviewed canonical PostgreSQL identity reconciliation

Historical accepted baseline 887366b242349d24fb13bc5cde5c574565f4533d, Domain run 48526023432. Candidate evidence SHA 5d99dcba7a6f2c2d8d65632e79fa28237808835d, Domain run 49006674360. Actual raw ZIP archives independently downloaded; CRC, XML failure/error and flaky/rerun exclusion verified; exact-sha.txt checked; all suite sets equal and disjoint. Counter comparison uses (classname, testcase name, outcome, multiplicity) with canonical sorted compact JSON and SHA256 as in rm_ci_single_pg_contract.py.

| Shard | Baseline artifact | Baseline ZIP SHA256 | Observed artifact | Observed ZIP SHA256 |
|---|---:|---|---:|---|
| pg-1 | 16398362768 | 5ecc8951092fcb7030f2619461607343a01c553c82436bdc72602c67c1554247 | 16631455771 | 63b0b66996da64d5d9aae251a94c7ab8104319b5ccef0c5bee0294221bb7905f |
| pg-2 | 16397623582 | d0e21fe94fa2b9ce907f8b75bb0f6677736cf32554ee84e0acc828e97b4df1e0 | 16631490627 | c20c7e0ac127a01a0a89d4bd8b906d2ba87050e9796cbeab6386c0b12649c794 |
| pg-3 | 16398078121 | bed2e8452e16787275abe4f9d8b4cd6c209e4dba690c087b62bd4f0dcf4702ee | 16631545133 | c5e488d6c5254801e6f7bfd9f1193137141e8d0f5b286fcdc5af3595d0e41be5 |

No removed identities, no changed outcomes, no new skips, no duplicate suite ownership, exactly six additive passing cases:

- pg-2 kz.rm.http.RmHttpErrorHandlerTest#nativeAuthRateLimitContractMatchesSafeHandler — RFC 9457 rate-limit contract, retry/no-store headers and native auth OpenAPI.
- pg-2 kz.rm.inventory.InventoryTransferStocktakeQualificationTest#postgresTransferVsWriteOffBothCommitOrdersPreserveStockAndLedger — actual PG lock edge, both commit orders and stock/ledger invariants.
- pg-3 kz.rm.crm.CrmR1aQualificationTest#uxR412bCurrentKatoRootsHaveUniquePrefixesAndCoverCrmEligibleCodes — canonical KATO region mapping.
- pg-3 kz.rm.crm.CrmR1aQualificationTest#uxR412bRegionZoneUsesKatoPrefixAndTenantScopedFilter — tenant-scoped region filtering.
- pg-3 kz.rm.crm.CrmR1aQualificationTest#r81MvcMutationRedactionAndOpenEndedContractProjection — MVC PII and nullability.
- pg-3 kz.rm.iam.IamNativeHttpQualificationTest#r81NativeKatoCrmSelectorAndMutationWireShape — native authenticated KATO/CRM wire shape.

Source methods inspected at successor 20a76eee9a1c196a170fa48a0e8d6a602bfe851d. Historical expected union 182/1731/1691/40, digest ee2f14b41771c0dd1cba3e033d35689532cc184f27fd556b0f68151c6daa9c7d. New reviewed expected union 182/1737/1697/40, digest f182994d97949e5798c58accdf269c9820d92ebd3df8b8433bb0f1a4fa6dc6b4. PG1 unchanged; PG2 736 total/730 passed/6 skipped; PG3 854 total/820 passed/34 skipped. Assignment and assignment digest unchanged.

Update only strict expected identities in shard plan and canonical serial/aggregate consumer. No source provenance, verification predicate, artifact role, skip policy, or mandatory gate changes. Diagnostic archives are comparison evidence only, never admitted as canonical artifacts. Fresh exact-SHA sharded execution and aggregation still required. Intelligence populated historical dependency HTTP429 remains infrastructure RQ; source schema passed. FAS106 unchanged, production HOLD. No backend or feature scope changes.

Final frontend successor adds three deterministic ordinary-staff discovery tests: authorized empty queue and denial/inactive exclusion, rate-limit fail-closed, and fresh revocation check before opening stale selection. Shared typed failure classifier. Expected fixture target 102; no actual pass claim. Frontend path change triggers fresh candidate CI on the same successor that contains the reviewed 1737-case canonical baseline.

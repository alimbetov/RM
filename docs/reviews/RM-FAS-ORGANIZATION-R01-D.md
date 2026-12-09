# RM-FAS-ORGANIZATION-R01-D — Evidence persistence checkpoint

Issue #18. RM-FAS-FINAL; status QUALIFICATION_PENDING. Historical named execution evidence, not current exact-SHA release admission or AUDITED. MVP frozen; production HOLD.

## Evidence provenance
Accepted execution SHA for this evidence: 896e01932615322a20ecbb43fa6675e6653ace27. [Domain PostgreSQL run 47310619777 / job 144964723492](https://github.com/alimbetov/RM/actions/runs/47310619777/job/144964723492), [artifact 15829331710](https://github.com/alimbetov/RM/actions/runs/47310619777/artifacts/15829331710). Run attempt not independently confirmed. Original archive independently hashed and inspected using Python zipfile, hashlib and ElementTree: SHA-256 27de61d8c48d8b0934dba5101d5eb60929f0f1bbd660bfe759862d42ef5654ed matches GitHub metadata. Every listed testcase has no failure, error or skipped element; suite totals agree. No new Maven execution claimed. Names below preserve original XML case identity.

## D.1–D.3: 28 named cases, zero failures/errors/skips

### OrganizationLocationLifecycleQualificationTest: 12/12 PASS
XML: TEST-kz.rm.organization.OrganizationLocationLifecycleQualificationTest.xml
SHA-256: 34747c014d79665f68bfcbcec4247a123ea88de4f0a0e190b491b9a61889952f

- `typedCreateUpdateNoOpStaleAndUnicodeAreAuditedAtomically` — PASS
- `postgresDeactivationFencesConcurrentReceipt` — PASS
- `enterpriseSuspensionFencesStockAndLocationsWithoutAffectingOtherTenant` — PASS
- `katoCannotRewriteWarehouseHistoryAndCrossTenantUpdatesAreScoped` — PASS
- `updateRollbackDoesNotPersistAuditOrProfile` — PASS
- `postgresDeactivateBeforeTransferRejectsBothLedgerLegs` — PASS
- `urR32OrganizationLocationGrantRevocationAndForeignTenantHaveZeroEffects` — PASS
- `branchAndPointOfSaleHaveCompleteLifecycleButNeverAdmitWarehouseStock` — PASS
- `reservationsAndOpenStocktakeBlockDeactivation` — PASS
- `postgresTransferBeforeDeactivateCommitsAndPauseSeesDrainedStock` — PASS
- `r14ConcurrentProfileVersionCannotOverwriteCommittedPause` — PASS
- `stockBearingWarehouseCanPauseButCannotCloseUntilLawfulWriteOff` — PASS


### OrganizationLocationQueryQualificationTest: 6/6 PASS
XML: TEST-kz.rm.organization.OrganizationLocationQueryQualificationTest.xml
SHA-256: 6d87f6b953fd9df56482f6494889ed20169a8065eeaaf2011d3e61caacc084fd

- `tcrud03SameGlobalMemberDifferentLocationGrantsAndForeignIdDenied` — PASS
- `postgresLocationCreationFencesConcurrentPermissionRevocation` — PASS
- `paginationAndFiltersUseTenantBoundary` — PASS
- `stockQueryIsTenantScopedAndSupportsLocationAndAvailableFilter` — PASS
- `verifiedLocationFacadeAndTransactionRollback` — PASS
- `nameSearchIsLiteralNormalizedAndTenantScoped` — PASS


### OrganizationLocationR11ConcurrencyQualificationTest: 10/10 PASS
XML: TEST-kz.rm.organization.OrganizationLocationR11ConcurrencyQualificationTest.xml
SHA-256: ca0fb5133dc08acd5015eb75f114a7bec67402c6be6c8df6627f88d0c40a0cb4

- `postgresDeactivationWinsThenReceiptCannotInitializeOrPost` — PASS
- `postgresDeactivationWinsThenNewConfirmationRollsBackToPlaced` — PASS
- `postgresRevokeWaitsForAdmittedMutationAndSubsequentWriteIsDenied` — PASS
- `postgresSameVersionCompetingProfilesOnlyOneMutationAndAuditCommit` — PASS
- `postgresCommittedTransferWinsAndPauseRetainsPhysicalLedgerConservation` — PASS
- `postgresReactivationWinsAgainstConcurrentClose` — PASS
- `postgresCloseWinsAgainstConcurrentReactivation` — PASS
- `postgresConfirmedOrderWinsThenDeactivationIsBlockedByReservation` — PASS
- `postgresPausedTargetWinsThenTransferCannotCreateAnyLeg` — PASS
- `postgresReceiptWinsThenDeactivationWaitsAndPreservesPostedMovement` — PASS

## Disposition
Lifecycle, persisted stock/reservation invariants, tenant/location scope, rollback, competing writers and revocation cases have historical execution evidence. Remaining: applicability to current HEAD, route inventory and per-operation Native HTTP/DTO/OpenAPI and RBAC reconciliation, BSR mapping, current exact-SHA admission. No operation/controller AUDITED in this checkpoint; denominator not established here. Frontend qualification pending. No runtime change.


## GAZ-FIN-READ.06Q-R3 — actual bounded acceptance

Execution SHA `f637464a9d189c7a76d5788d959b27a6672beb36`, branch base_dev. All 26 push workflows SUCCESS; [Exact-SHA push 48237215505 / 148075190325 attempt 1](https://github.com/alimbetov/RM/actions/runs/48237215505/job/148075190325): all mandatory technical verification stages SUCCESS; explicit production release step SKIPPED. Manifest schema RM-QA-01B/v2, matching repository/branch/SHA; workflowGate PASS / ALL_EVIDENCE_READY, qa01bGate, developmentCiGate, managementEvidenceGate PASS, evidenceErrors empty. 5829 executions / 5081 passed / 748 skipped / zero errors/failures (overlapping executions, not unique tests). Business/consolidated/production/admission HOLD. This is actual push-manifest acceptance for bounded FAS; no separate workflow_dispatch or production release gate claim. [Manifest 16254608650](https://github.com/alimbetov/RM/actions/runs/48237215505/artifacts/16254608650) SHA-256 `cef2c39f1faa34808ed71ca041df3e6273d6e155c56359f71dd93e0eea1a85db`; [Domain 16254369441](https://github.com/alimbetov/RM/actions/runs/48237215201/artifacts/16254369441) SHA-256 `19bd35b691b74ab2aebd45b098c627e835e475852443de7e24cb9f543a763b8b`; [QR 16254298247](https://github.com/alimbetov/RM/actions/runs/48237215373/artifacts/16254298247) SHA-256 `491f5af38decd497b652e5de2f2ee4990b3c64132e1423f0ff5bad1fe5a3d844`; [W3 16253671304](https://github.com/alimbetov/RM/actions/runs/48237215408/artifacts/16253671304) SHA-256 `4bb76aa797ed8a5359d9789287fbc2a6e28b25ddbce038bb3d732cd362ea766b`. Independently downloaded, hashed, CRC checked; exact-sha.txt in QR and W3 matches. Domain and QR full Native HTTP 47 each (45 PASS, 2 skips); all named required cases passed unskipped. Domain Native XML `26344d83173a32ddb40d52d5da60acfaeffad153ed42c6590017b217fe4a36dd`; QR Native XML `4270deeabb07b235be574b54ec68b09f22c52f0b83e58cf4dc6374a06ffb04d8`; W3 R02 3/3 XML `0f45dc9e28ca1cd4aaffbe7277d8b56af0d5c874fd8819dc4bffc75cd516561a`; W3 storefront 5/5 XML `db714f3a9fe5253675f6d6fee35d9528677ea0cafcab0fa4608b786105035689`. QR and W3 runtime reconciliation identical SHA-256 `18c1cb793237976e6ea192da228960c8feac8821b56484335960714452fc532e`; five operations REVIEWED_DOCUMENT / SESSION; route inventory 361 unchanged. Actual frontend report at execution SHA active 378, staged 13, registered 64 active +13 staged, five candidates all ACTIVE_CONTRACT and NOT_REGISTERED before promotion. Candidate promotion 77 -> 82 (69 active +13 staged), requires fresh successor report; controller count stays 10. No controller/module-wide closure; no new API/DDL/production Java, no annotation or gate changes. Finance settlement/Marketing/Subscription PARKED. Feature Freeze ACTIVE.

### Currency Policy — bounded 2-operation admission

Existing GET policy and GET allowed use the same current nondelegable TENANT_RBAC_MANAGE owner check under transaction/tenant fence. organizationLifecycleAndCurrencyPolicyUseNativeAdmission compares all six policy fields and every ordered allowlist row with independent SQL; anonymous and unknown tenant both routes denied; policy/allowlist/event snapshots unchanged. TenantCurrencyPolicyQualificationTest 14/14; QR XML `302b3e703bcc2af9e03b8e2b2fc69b2defedb57b7d9007153aa5244c554b9156`, cur02 foreign GET and same-tenant viewer list denial. Actual recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions tests shared current owner-only authorization after transfer; not a direct currency-policy transfer HTTP test. This is scoped owner read admission, not all currency mutations, lifecycle or a separate finance service; remaining controller operations not promoted. Existing shared authorization evidence is supporting, no dedicated read-vs-transfer race or globally immutable multi-request snapshot claimed.

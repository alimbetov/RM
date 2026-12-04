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

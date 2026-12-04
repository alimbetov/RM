# RM-FAS-KMS-R01-EF — Evidence persistence checkpoint

Issue #18. RM-FAS-FINAL; status QUALIFICATION_PENDING. Historical named execution evidence, not current exact-SHA release admission or AUDITED. MVP frozen; production HOLD.

## Evidence provenance
Accepted execution SHA for this evidence: 896e01932615322a20ecbb43fa6675e6653ace27. [Domain PostgreSQL run 47310619777 / job 144964723492](https://github.com/alimbetov/RM/actions/runs/47310619777/job/144964723492), [artifact 15829331710](https://github.com/alimbetov/RM/actions/runs/47310619777/artifacts/15829331710). Run attempt not independently confirmed. Original archive independently hashed and inspected using Python zipfile, hashlib and ElementTree: SHA-256 27de61d8c48d8b0934dba5101d5eb60929f0f1bbd660bfe759862d42ef5654ed matches GitHub metadata. Every listed testcase has no failure, error or skipped element; suite totals agree. No new Maven execution claimed. Names below preserve original XML case identity.

## E/F: 38 named cases, zero failures/errors/skips

### KmsFencedJobQualificationTest: 6/6 PASS
XML: TEST-kz.rm.security.kms.KmsFencedJobQualificationTest.xml
SHA-256: c41a584bf679ceaaa61bd14b3bcc2bf59b5be362f65cf4db2425a0d9cd8565e3

- `expiredOldWorkerCannotCommitAfterSuccessorAcquiresLease` — PASS
- `concurrentAcquireElectsOnlyOneWinner` — PASS
- `callbackThatOutlivesItsLeaseMustRollbackBeforeCommit` — PASS
- `callbackFailureRollsBackItsDatabaseMutation` — PASS
- `tenantLeaseAndTokenSurviveServiceReconstruction` — PASS
- `onlyOneOwnerCanClaimUnexpiredTenantLease` — PASS


### KmsKeyPromotionQualificationTest: 8/8 PASS
XML: TEST-kz.rm.security.kms.KmsKeyPromotionQualificationTest.xml
SHA-256: d363ae82f1c4502b35e8295738e520538b03efbee055fb23832fe2592bd01ded

- `nextPromotionCannotDiscardUnmigratedPreviousGeneration` — PASS
- `futureDateAndBusinessTransactionAreNotAdmitted` — PASS
- `twoContendersCommitExactlyOnePromotion` — PASS
- `promotionWaitsForAdmittedWriterCommit` — PASS
- `promotionAndAuditAreOneAtomicCommit` — PASS
- `atomicPromotionPreservesTextFileSearchAndRestartReadability` — PASS
- `productionGuardRemainsClosedAndPostgresAuditIsImmutable` — PASS
- `corruptReadyEnvelopeRollsBackWithoutChangingActive` — PASS


### KmsPersistedRoundTripTest: 4/4 PASS
XML: TEST-kz.rm.security.kms.KmsPersistedRoundTripTest.xml
SHA-256: 3b48c6705d68840622818e6714c085d2af85a3ae91c4b4b8bcdd8de3cd8d03ad

- `simultaneousProvisionCallsReuseExactlyOneKey` — PASS
- `persistedEnvelopeRestoresUsingFreshCryptoInstance` — PASS
- `rejectsMalformedBinaryEnvelope` — PASS
- `enforcesOneDecryptOnlyAndMonotonicGeneration` — PASS


### KmsRelationalReencryptionQualificationTest: 6/6 PASS
XML: TEST-kz.rm.security.kms.KmsRelationalReencryptionQualificationTest.xml
SHA-256: 688ff38fd807f77dfdf174694827bd68efe0c160f722447086b9bc62649a75a1

- `lockedBusinessRowAbortsBatchWithoutOverwritingPg` — PASS
- `boundedRestartReplayAndTenantIsolationPg` — PASS
- `corruptCiphertextRollsBackEntireBatchPg` — PASS
- `inventoryDistinguishesMalformedHeadersFromMigratedRowsPg` — PASS
- `completeMaintenanceResumesFromDatabasePg` — PASS
- `archiveOnlyAfterMigrationAndReuseSlotPg` — PASS


### KmsRotationPreparationQualificationTest: 7/7 PASS
XML: TEST-kz.rm.security.kms.KmsRotationPreparationQualificationTest.xml
SHA-256: 476d59da64a70628ce66e1bdbe3487336ed416cd2d6ed9342979a48c2eeb1736

- `readyPreparationRollsBackIfSearchKeyCannotBeRecovered` — PASS
- `futureDueDateDoesNotAllocateNextGeneration` — PASS
- `preparationIsDurableAndNeverPromotesOrExposesReady` — PASS
- `businessTransactionRetainsWriterFenceUntilCompletion` — PASS
- `realFileCryptoUsesPersistedActiveSlotAndRejectsMissingAdmission` — PASS
- `concurrentPreparationHasOneWinner` — PASS
- `preparationRejectsAmbientBusinessTransactionBeforeLeaseAcquisition` — PASS


### RootKeyRewrapTest: 1/1 PASS
XML: TEST-kz.rm.security.kms.RootKeyRewrapTest.xml
SHA-256: 98e04ed97e5752194ce5df360fc861fb069de262fd735210b7d8ea8447eb7ecf

- `rewrapPreservesDekAndPersonnelSearchKeyAndRejectsWrongContext` — PASS


### TenantKeyServiceTest: 6/6 PASS
XML: TEST-kz.rm.security.kms.TenantKeyServiceTest.xml
SHA-256: 727a8e4a1132cc69e738b2de40bfe03a34cd2ead247c90a978aee062996444b8

- `independentSearchKeyPreservesLegacyHmacAndSurvivesServiceReconstruction` — PASS
- `encryptDecryptAndRejectWrongContext` — PASS
- `doesNotReplaceLegacyKeyWithNewGeneration` — PASS
- `simultaneousSearchKeyBootstrapCommitsOneWrappedKey` — PASS
- `wrongTenantFails` — PASS
- `provisionsOneRowWithThreeSlots` — PASS

## Disposition
Atomic promotion, historical decryptability, relational migration, reference inventory tests, lease fencing, persisted envelope reconstruction and root KEK rewrap have historical execution evidence. KMS internal owner journeys, no invented public API. Full current consumer/reference inventory (including retained legacy data and approved exclusions), owner-domain coverage and consistent backup/restore including historical decryptability remain open; reconstruction is not a full backup/restore drill. Current exact-SHA applicability pending; no AUDITED promotion, no runtime change. Production HOLD.

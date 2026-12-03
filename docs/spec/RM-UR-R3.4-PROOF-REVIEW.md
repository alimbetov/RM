# UR-R3.4 — Evidence review of five previously unlinked R3-v1 capabilities

**Branch:** `base_dev`. **Scope:** five proof gaps, without changing 75 requirement IDs, the 16 domain rows, delivery flags or the 19 role/concurrency JUnit cases.

**Admission:** This file documents a source-and-assertion review. The canonical `proof` is **declared** in the catalogue; `VERIFIED_INTERNAL` is only computed by RM-QA-01B from the exact commit's successful, unskipped Surefire XML and matching artifact provenance. A previous successful SHA does not qualify a later revision. **Production HOLD**.

| Requirement | Unique canonical test | Required artifact | Substantive assertions | Qualification boundary |
|---|---|---|---|---|
| `INV-02` | `InventoryReservationQualificationTest.reservationReleaseAndIdempotentReplay` | `kms-postgres-surefire` | Reserve 3, on-hand unchanged, reserved +3; same-key replay preserves reservation ID; release and repeated release; reserved back to 0; rejected fulfill after release; exactly two immutable reservation events | Core reserve/release; concurrency and multi-tenant are separately exercised in `twoConcurrentOrdersCannotOversellSameSku`, `tenantIsolationAndReservationEventImmutability` and UR-R3.2/R3.3 |
| `FIL-05` | `RustFsRealClamAvE2ETest.realClamdRespondsCleanInfectedAndFailClosedForUnavailableEndpoint` | `rustfs-real-infra-e2e-surefire` | Actual S3-compatible RustFS object staging and retrieval through ClamAV adapter, clean verdict; EICAR infected verdict; unreachable clamd => ERROR, no false clean; real services are started in the required RustFS workflow | This proves integrated real RustFS + ClamAV scanning. RustFS restart, restored volume and PG metadata remain independently evidenced by other required stages; not a production storage SLA |
| `ORG-04` | `OrganizationLocationQueryQualificationTest.paginationAndFiltersUseTenantBoundary` | `kms-postgres-surefire` | Two tenants with same-name warehouses; type and name filters; paged list and counts; cross-tenant ID absent; foreign get rejected; max page validation | Owner/source-of-truth location queries, not all authorization-role combinations (those have UR-R3.2) |
| `KMS-01` | `KmsPersistedRoundTripTest.persistedEnvelopeRestoresUsingFreshCryptoInstance` | `kms-postgres-surefire` | Tenant key provision, encrypt, persisted byte array, reload, fresh crypto service reads wrapped tenant DEK from DB, decrypts exact original, rejects wrong crypto context | Synthetic PostgreSQL persisted envelope; not external HSM/KMS resilience |
| `KMS-03` | `KmsDeploymentGuardTest.urR34DeploymentConfigurationAcceptsPairedLifecycleFlags` | `kms-postgres-surefire` | Both supported modes accept disabled flags and paired enabled flags; mismatched flags, unknown and malformed modes fail closed | Java configuration guard only; execution in PG suite does not prove distributed fencing or external HSM. Paired lifecycle activation is separately gated by the mandatory PostgreSQL service tests below |

## Rules for acceptance

1. The original 75 requirements across 16 assessment domains remain the complete unchanged denominator of R3-v1. Implementation is still 46/75. A proof binding never changes the number of implemented features.
2. Each of these five proof bindings is unique among canonical R3 requirements; `rm_r3_functional_coverage.assess` rejects duplicate artifact/suite/method proof keys.
3. The crosswalk validator now requires these **exact five reviewed proof keys**; names and test contents must be reviewed before intentional future changes. `qualifed=false` in the crosswalk is static; executed evidence is derived from GitHub Actions, not written into source.
4. RM-QA-01B `REQUIRED_CASES` includes all four PostgreSQL keys, the separate real-infrastructure RustFS key, and the eleven named KMS lifecycle cases listed below. A skipped or absent method blocks the exact-SHA gate.
5. `41/75` is the previous baseline of *declared* canonical proofs. The new candidate is `46/75` declared bindings. Only a completed successful exact-SHA gate may report `46/75` **verified internal**.
6. Production KMS/HSM, independent multi-JVM operational rotation, cross-page tenant-wide inventory snapshot and production admission are not established by this proof review. **PRODUCTION HOLD**.

## Future audit triggers

A change to `InventoryReservationService`, `RustFsFileStorage`, `ClamAvFileScanner`, `OrganizationLocationQueryService`, `TenantCryptoService`, `KeyWrappingService` or `KmsDeploymentGuard` requires rerunning the same mandatory proof at the updated SHA. The exact-SHA gate does that for every qualifying `base_dev` push.

## Pre-merge reconciliation — KMS paired maintenance

Source baseline `55106dd715743411f1cceb1c7c1e54dd3a8d2473`. The old immutable-only guard proof is superseded by the reviewed paired lifecycle flag contract. KMS-03 retains its capability identity; KMS-04 is not promoted by this change. The actual PostgreSQL job [144199278775](https://github.com/alimbetov/RM/actions/runs/47090860854/job/144199278775) reported deployment guard 5/5, fenced jobs 6/6, promotion 8/8 and relational re-encryption 6/6 without skips. Exact-SHA admission now explicitly requires these additional service methods in the general PostgreSQL artifact:

- `KmsFencedJobQualificationTest#expiredOldWorkerCannotCommitAfterSuccessorAcquiresLease`
- `KmsFencedJobQualificationTest#concurrentAcquireElectsOnlyOneWinner`
- `KmsFencedJobQualificationTest#callbackThatOutlivesItsLeaseMustRollbackBeforeCommit`
- `KmsKeyPromotionQualificationTest#twoContendersCommitExactlyOnePromotion`
- `KmsKeyPromotionQualificationTest#promotionWaitsForAdmittedWriterCommit`
- `KmsKeyPromotionQualificationTest#promotionAndAuditAreOneAtomicCommit`
- `KmsRelationalReencryptionQualificationTest#boundedRestartReplayAndTenantIsolationPg`
- `KmsRelationalReencryptionQualificationTest#corruptCiphertextRollsBackEntireBatchPg`
- `KmsRelationalReencryptionQualificationTest#lockedBusinessRowAbortsBatchWithoutOverwritingPg`
- `KmsRelationalReencryptionQualificationTest#completeMaintenanceResumesFromDatabasePg`
- `KmsRelationalReencryptionQualificationTest#archiveOnlyAfterMigrationAndReuseSlotPg`

These prove the selected database lease, fencing, promotion, migration and archival contracts, not an external HSM, production rollout or complete independent-JVM operational certification. No change to production code, role cases, capability denominator, deployment flags or release policy. New SHA evidence pending; strict dispatch remains required.

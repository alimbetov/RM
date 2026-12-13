#!/usr/bin/env python3
"""RM-QA-01B: fail-closed, exact-SHA CI evidence verifier (stdlib only)."""
import hashlib
import json
import os
from pathlib import Path
import sys
import urllib.error
import urllib.request
import urllib.parse
import zipfile
from io import BytesIO
import xml.etree.ElementTree as ET

from rm_r3_functional_coverage import assess
from rm_ci_canonical_single_pg import PROTOCOL as SINGLE_PG_PROTOCOL, verify_canonical_archive
from rm_ci_pg_canonical_shards import PROTOCOL as SHARDED_PG_PROTOCOL
from rm_user_role_qualification import assess_role_cases
from rm_mvp_service_evidence import assess as assess_mvp_service
from rm_seller_edit_evidence import REQUIRED_SHORT as SELLER_EDIT_CASES, REQUIRED_FULL as SELLER_EDIT_FULL
from verify_ret04_global_artifact import (verify_target_archive, verify_full_archive,
                                          verify_upgrade_archive, WORKFLOW as RET04_WORKFLOW)

ROOT = Path(__file__).resolve().parents[2]
MANIFEST = Path("rm-exact-sha-manifest.json")
REQUIRED = {
    "RM Domain Security and PostgreSQL Qualification": ("kms-h2-surefire", "kms-postgres-surefire", "iam-pii-populated-pg-surefire"),
    "CRM R1.2 Populated PostgreSQL Upgrade Qualification": ("crm-r12-populated-upgrade-surefire",),
    "INVENTORY 0081 Populated PostgreSQL Upgrade Qualification": ("inventory-0081-populated-postgresql",),
    "SALES 08.4 Populated PostgreSQL Upgrade Qualification": ("sales-084-populated-postgresql",),
    "RustFS Real Infrastructure E2E": ("rustfs-real-infra-e2e-surefire",),
    "RM TASK R2 Service Qualification": ("rm-task-h2-{sha}", "rm-task-postgresql-{sha}"),
    "RM TASK R3.2A Populated PostgreSQL Upgrade Qualification": ("rm-task-r32a-populated-pg-{sha}",),
    "RM TASK R32B T00 PostgreSQL Contract Qualification": ("rm-task-t00-postgresql-{sha}",),
    "RM CUR-R2C Policy Schema PostgreSQL Qualification": ("cur-r2c-policy-pg-{sha}", "cur-r2c-populated-pg-{sha}", "cur-r2c-anchor-populated-pg-{sha}", "cur-r2c-revoke-populated-pg-{sha}"),
    RET04_WORKFLOW: ("qr07-r0-r1-{sha}", "qr07-full-pg-{sha}", "returns-0300-upgrade-{sha}"),
    "RM Intelligence A1 PostgreSQL Source Schema": ("rm-intelligence-a1-schema-{sha}", "rm-intelligence-populated-seal-{sha}"),
    "RM MVP W2-W5 Service Journeys PostgreSQL Qualification": ("rm-mvp-w25-strict-pg-{sha}",),
}
# Required suite names are checked against actual test XML, never workflow labels alone.
SUITES = {
    "RM Domain Security and PostgreSQL Qualification":
        ("CommercialCoreE2EQualificationTest", "AutoOrderR1QualificationTest",
         "TenantRbacQualificationTest", "TenantRbacRevocationQualificationTest",
         "CrmR1aQualificationTest", "CrmInteractionQualificationTest",
         "CatalogQualificationTest", "SellerOfferQualificationTest",
         "StorefrontManagementQualificationTest", "InventoryMovementQualificationTest",
         "InventoryTransferStocktakeQualificationTest", "FilesR10bQualificationTest",
         "OrganizationLocationLifecycleQualificationTest", "KatoTerritoryQualificationTest",
         "KmsFencedJobQualificationTest", "AuditRetentionQualificationTest",
         "SalesOrderQueryQualificationTest", "UserRoleMatrixR31QualificationTest",
         "MvpServiceWarehouseAdmissionQualificationTest",
         "IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "MvpServiceCurrencyStartupQualificationTest",
         "BusMvpServiceJourneyQualificationTest",
         "QrMvpServiceJourneyQualificationTest"),
    "INVENTORY 0081 Populated PostgreSQL Upgrade Qualification":
        ("InventoryMovementQualificationTest",),
    "SALES 08.4 Populated PostgreSQL Upgrade Qualification":
        ("SellerOfferQualificationTest",),
    "RustFS Real Infrastructure E2E":
        ("RustFsLiveInfrastructureE2ETest", "RustFsRealClamAvE2ETest"),
    "CRM R1.2 Populated PostgreSQL Upgrade Qualification":
        ("CrmR1aQualificationTest",),
    "RM TASK R2 Service Qualification": ("TaskServiceQualificationTest",),
    "RM TASK R3.2A Populated PostgreSQL Upgrade Qualification": ("TaskServiceQualificationTest",),
    "RM TASK R32B T00 PostgreSQL Contract Qualification": ("CrmInteractionQualificationTest",),
    "RM CUR-R2C Policy Schema PostgreSQL Qualification": ("FxAutoPolicySchemaPgTest", "FxAutoRollingLimitEvaluatorTest", "FxAutoDryRunTest", "FxAutoOwnerAdmissionQualificationTest", "TenantCurrencyPolicyQualificationTest", "SkuFxSellerApprovalQualificationTest"),
    RET04_WORKFLOW: ("QrWarehouseHandoverQualificationTest",),
    "RM Intelligence A1 PostgreSQL Source Schema": ("IntelligenceSourceSchemaQualificationTest", "IntelligenceB1ContractTest", "CanonicalFactEncodingTest"),
    "RM MVP W2-W5 Service Journeys PostgreSQL Qualification": ("BusMvpServiceJourneyQualificationTest", "QrMvpServiceJourneyQualificationTest", "MvpServiceWarehouseAdmissionQualificationTest", "MvpServiceCurrencyStartupQualificationTest"),
}

# Exact TASK contract: 53 legacy methods, four XD recovery cases and one OIDC scope case.
# Keep explicit method identities and exact H2 omission set, not a lower bound
# on counts or an inference from whatever tests happen to exist in the source.
TASK_SUITE = "TaskServiceQualificationTest"
TASK_METHODS = frozenset({
    "t01ManagerCreatesAssignedTaskAndEmployeeCompletesHistory",
    "t02TenantIsolationAndEmployeeCannotManageOrArchive",
    "t03StaleVersionAndInvalidTransitionLeaveNoEvent",
    "t04PostgresqlConcurrentStartAllowsExactlyOneTransition",
    "t05PostgresqlImmutableTaskHistoryRejectsTampering",
    "t06ReassignmentHistoryCapturesBothEmployeesAndRevokesOldVisibility",
    "t07SuspendedAssigneeCannotReceiveNewTaskOrReassignment",
    "t08PostgresqlSuspensionWaitsUntilAdmittedCreationCommits",
    "t09LegacyNullAssigneeCanBeAssignedWithoutLosingAudit",
    "t10TitleVocabularyRejectsSensitiveFreeTextWithoutWrites",
    "t11LostResponseRetryReturnsSameTaskWithoutDuplicateTransition",
    "t12EarlierTaskPermissionRevocationDeniesExecutionWithoutWrites",
    "t13EarlierMembershipRevocationDeniesAssigneeCreation",
    "t14PostgresqlRoleRevocationWaitsForAdmittedExecutionCommit",
    "t15PostgresqlMembershipRevocationWaitsForTaskAssignmentCommit",
    "t16LostResponseAssignmentRetryUsesOneImmutableEvent",
    "t17ArchiveRetryAndCrossTaskKeyCollisionFailClosed",
    "t18CrmFollowupCreationRetryAndScopedLinkRead",
    "t19CrmFollowupRejectsForeignAndClosedInteractionWithNoTasks",
    "t20CrmFollowupCannotReuseTaskRequestForAnotherInteraction",
    "t21PostgresqlCrmLinkIsImmutableAndCompositeTenantFkIsEnforced",
    "t22CrmFollowupRetryAfterSourceClosureReturnsOriginalTask",
    "t23ManagerReschedulePreservesDueEvidenceAndKeyedReplay",
    "t24TerminalTaskCannotRescheduleAndReplayedOldDueReceiptIsSuperseded",
    "t25ClosedCrmSourcePreservesLinkedTaskAndHistoryButRejectsNewLink",
    "t26RollbackBeforeFollowupCommitAllowsExactRequestRetry",
    "t27PostgresqlConcurrentRescheduleAndReassignmentHaveSingleWinner",
    "t28PostgresqlTwoManagersConcurrentReassignmentExactlyOneWins",
    "t29ManagerCancellationIsIdempotentAndNotArchival",
    "t30InProgressCancellationForbidsCompletionAndPreservesEvidence",
    "t31RequeueRemovesAssignmentAndManagerMayClaimForNewStaff",
    "t32RequeueRequiresStoppedWorkAndCannotBeStartedUnassigned",
    "t33CancelledCrmInteractionRequiresExplicitScopedReconciliation",
    "t34ReconciliationAndQueueRollbackLeaveNoPartialEvents",
    "t35PostgresqlCancelRacesWithEmployeeCompletionExactlyOneWins",
    "t36PostgresqlRequeueRacesWithReassignmentExactlyOneWins",
    "t37ReconciliationRejectsUnrelatedSourceAndForeignTenantWithoutTaskMutation",
    "t38PostgresqlSourceCancellationSerializesAgainstFollowupCreation",
    "t39ManagerQueuePaginatesAndHidesUnassignedTasksFromEmployee",
    "t40ManagerQueueCannotExposeAnotherTenantOrUnauthorizedRole",
    "xdDisabledEmployeeLosesAccessButManagerCanReviewAndTransferOpenWork",
    "xdUnavailableRecoveryRejectsActiveAssigneeAndRollsBackAtomically",
    "xdGlobalSuspensionAllowsRecoveryWithoutChangingMembership",
    "xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore",
    "t41CancelledCrmReconciliationPageAdvancesWithoutRepeatingTasks",
    "t42PostgresqlQueuePageDoesNotResurrectConcurrentlyClaimedTask",
    "t43FrozenReconciliationTraversalSurvivesConcurrentTaskCancellation",
    "t44SnapshotTenantAndActorPrivacyRequestReplayAndInvalidSource",
    "t45SnapshotRollbackBeforeCommitKeepsNoManifestAndRetryWorks",
    "t46PostgresqlSnapshotManifestAndEntriesAreImmutable",
    "t47PostgresqlConcurrentSnapshotSameRequestCommitsSingleSealedManifest",
    "t48PostgresqlSnapshotOverCapacityRejectsWithoutPartialManifest",
    "t49CommittedSnapshotReplaysAfterStatusChangeAndLostResponse",
    "t50SnapshotIntegrityVerifiesPersistedRowsAndDeniesForeignActor",
    "t51PostgresqlExactlyTenThousandTasksCaptureAndPageWithoutLoss",
    "t52PostgresqlCrmStatusRaceSerializesWithSnapshotCapture",
    "t53PostgresqlManagerRevocationRacesWithSnapshotCapture",
    "oidcReconciliationAndQueueDoNotExposeOtherManagersTasks",
    "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources",
    "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg",
})
TASK_PG_ONLY = frozenset({
    "t04PostgresqlConcurrentStartAllowsExactlyOneTransition",
    "t05PostgresqlImmutableTaskHistoryRejectsTampering",
    "t08PostgresqlSuspensionWaitsUntilAdmittedCreationCommits",
    "t14PostgresqlRoleRevocationWaitsForAdmittedExecutionCommit",
    "t15PostgresqlMembershipRevocationWaitsForTaskAssignmentCommit",
    "t21PostgresqlCrmLinkIsImmutableAndCompositeTenantFkIsEnforced",
    "t27PostgresqlConcurrentRescheduleAndReassignmentHaveSingleWinner",
    "t28PostgresqlTwoManagersConcurrentReassignmentExactlyOneWins",
    "t35PostgresqlCancelRacesWithEmployeeCompletionExactlyOneWins",
    "t36PostgresqlRequeueRacesWithReassignmentExactlyOneWins",
    "t38PostgresqlSourceCancellationSerializesAgainstFollowupCreation",
    "xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore",
    "t42PostgresqlQueuePageDoesNotResurrectConcurrentlyClaimedTask",
    "t46PostgresqlSnapshotManifestAndEntriesAreImmutable",
    "t47PostgresqlConcurrentSnapshotSameRequestCommitsSingleSealedManifest",
    "t48PostgresqlSnapshotOverCapacityRejectsWithoutPartialManifest",
    "t51PostgresqlExactlyTenThousandTasksCaptureAndPageWithoutLoss",
    "t52PostgresqlCrmStatusRaceSerializesWithSnapshotCapture",
    "t53PostgresqlManagerRevocationRacesWithSnapshotCapture",
    "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg",
})


def task_evidence_errors(artifact_name, counts, executed_cases, skipped_cases):
    h2 = artifact_name.startswith("rm-task-h2-")
    expected_skips = {(TASK_SUITE, n) for n in TASK_PG_ONLY} if h2 else set()
    expected_passes = {(TASK_SUITE, n) for n in TASK_METHODS} - expected_skips
    actual_skips = {(row["suite"], row["test"]) for row in skipped_cases}
    expected_counts = {"tests": len(TASK_METHODS), "failures": 0, "errors": 0,
                       "skipped": len(expected_skips)}
    errors = []
    if counts != expected_counts:
        errors.append(f"{artifact_name}: TASK exact counters expected {expected_counts}; actual {counts}")
    if executed_cases != expected_passes:
        errors.append(f"{artifact_name}: TASK exact method mismatch; missing {sorted(expected_passes-executed_cases)}; unexpected {sorted(executed_cases-expected_passes)}")
    if actual_skips != expected_skips:
        errors.append(f"{artifact_name}: TASK exact skip mismatch; missing {sorted(expected_skips-actual_skips)}; unexpected {sorted(actual_skips-expected_skips)}")
    return errors


# These PostgreSQL interleavings must execute, not merely appear as skipped classes.
REQUIRED_CASES = {
    "rm-intelligence-a1-schema-{sha}": {
        ("IntelligenceSourceSchemaQualificationTest", "migratedSourceColumnsAndOrderedTenantPrimaryKeys"),
        ("IntelligenceSourceSchemaQualificationTest", "sourceNumericAndTimestampTypesArePreserved"),
        ("IntelligenceB1ContractTest", "dstDaysUseCalendarNotFixedSeconds"),
        ("IntelligenceB1ContractTest", "decadeLeapMonthAndIsoWeekBoundaries"),
        ("IntelligenceB1ContractTest", "allSevenPeriodsAndVersion"),
        ("IntelligenceB1ContractTest", "invalidCalendarRejected"),
        ("IntelligenceB1ContractTest", "registryRejectsWrongSelectionAndVersion"),
        ("IntelligenceB1ContractTest", "allEightMetricDefinitionsAreExplicit"),
        ("CanonicalFactEncodingTest", "framingDistinguishesNullEmptyAndDelimiters"),
        ("CanonicalFactEncodingTest", "decimalScaleIsCanonical"),
        ("CanonicalFactEncodingTest", "fixedSalesV1V2GoldenVectors"),
        ("CanonicalFactEncodingTest", "fixedInventoryV1V2GoldenVectors"),
    },
    "rm-intelligence-populated-seal-{sha}": {
        ("IntelligenceSourceSchemaQualificationTest", "migratedSourceColumnsAndOrderedTenantPrimaryKeys"),
        ("IntelligenceSourceSchemaQualificationTest", "sourceNumericAndTimestampTypesArePreserved"),
    },
    "qr07-full-pg-{sha}": {
        ("QrWarehouseHandoverQualificationTest", "p1PostgresHandoverSalesAndInventoryAppendFailureRollsBackBothDomains"),
    },
    "rm-mvp-w25-strict-pg-{sha}": {
        ("BusMvpServiceJourneyQualificationTest", "busMvpJ1OrganizationEmployeeCustomerTaskSkuOrderStockHistoryPg"),
        ("BusMvpServiceJourneyQualificationTest", "canonicalSalesAndInventoryDigestOraclePg"),
        ("BusMvpServiceJourneyQualificationTest", "canonicalSourceAdmissionAndOwnerRollbackPg"),
        ("BusMvpServiceJourneyQualificationTest", "canonicalConcurrentReplayAndRollbackPg"),
        ("BusMvpServiceJourneyQualificationTest", "canonicalSourceSealingLockOrdersPg"),
        ("BusMvpServiceJourneyQualificationTest", "canonicalTenantSourceCollisionPg"),
        ("BusMvpServiceJourneyQualificationTest", "p2CanonicalDurableDiscoveryReplayAndBackfillPg"),
        ("BusMvpServiceJourneyQualificationTest", "p3L1ProjectionParityAndLateDuplicatePg"),
        ("BusMvpServiceJourneyQualificationTest", "b4RegionAndNomenclatureSnapshotsPg"),
        ("QrMvpServiceJourneyQualificationTest", "qrMvpJ1VerifiedListPriceToHandoverAndRestockPg"),
        ("QrMvpServiceJourneyQualificationTest", "qrMvpJ1NegotiatedPriceToHandoverAndQuarantinePg"),
        ("MvpServiceWarehouseAdmissionQualificationTest", "mvpW3StrictWarehouseAssignmentRequiredForConfirmAndFulfill"),
        ("MvpServiceWarehouseAdmissionQualificationTest", "mvpW3ReleaseCannotUseTenantGrantAfterWarehouseScopeRevocation"),
        ("MvpServiceCurrencyStartupQualificationTest", "mvpW2StrictServiceModeCannotStartWithPublicCurrencyAdmissionDisabled"),
    },
    "kms-postgres-surefire": {
        # GAZ-01-HQ: require the actual Native HTTP journeys, not only service aggregates.
        ("IamNativeHttpQualificationTest", "readyPickerOffboardingAndRehireUseNativeHttp"),
        ("IamNativeHttpQualificationTest", "reversePickerOffboardingAndRehireUseNativeHttp"),
        ("IamNativeHttpQualificationTest", "buyerChangeReversePickerOffboardingAndRehireUseNativeHttp"),
        # R1A.1Q employee lifecycle: required executed PostgreSQL XML.
        ("AuthorizedPlacedPreviewQualificationTest", "simulationOffboardingBeforeClaimAndCompletionPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationRecipientGrantRevocationBeforeCompletionPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationOffboardHoldsFenceBeforeClaimPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationOffboardHoldsFenceBeforeCompletePg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationCompletionCommittedBeforeOffboardPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationRealRehireDoesNotRevivePendingOrLeasedIntentPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationClaimOwnsFenceBeforeConcurrentOffboardPg"),
        ("AuthorizedPlacedPreviewQualificationTest", "simulationCompleteOwnsFenceBeforeConcurrentOffboardPg"),
        ("VirtualEnterpriseWorkforceSimulationTest", "enterpriseContinuesThroughHiringSuspensionHandoffAndOwnerTransfer"),
        ("QrWarehouseHandoverQualificationTest", "xdPickingAssignmentHandoffPreservesPicksAndFencesFormerAssignee"),
        ("QrWarehouseHandoverQualificationTest", "xdPickingRepackRequiresAllPhysicalReturnsAndFreshGeneration"),
        ("QrWarehouseHandoverQualificationTest", "xdPreparationPhysicalIncidentHoldsReadyAndRequiresExactRecheck"),
        ("QrWarehouseHandoverQualificationTest", "xdPreparationBuyerChangeAndReverseShortageKeepOriginalSnapshotAndReserves"),
        ("QrWarehouseHandoverQualificationTest", "xdPreparationMissingItemAndInterruptedWorkCannotAdvanceUntilReviewed"),
        ("IamAdminOwnerGovernanceQualificationTest", "xdOwnershipPostgresAcceptAndCancelSerializeBothCommitOrders"),
        ("IamAdminOwnerGovernanceQualificationTest", "xdOwnershipPostgresAcceptAndSuccessorSuspensionSerializeBothCommitOrders"),
        ("IamAdminOwnerGovernanceQualificationTest", "xdOwnershipRollbackAfterAcceptancePreservesWholeFootprintAndAllowsRetry"),
        ("IamAdminOwnerGovernanceQualificationTest", "xdOwnershipPostgresDemotionFailureAfterPromotionRollsBackEveryEffect"),
        ("IamAdminOwnerGovernanceQualificationTest", "xdOwnershipPostgresNormalTransferAndEmergencyRecoveryRespectOwnerFence"),
        ("InventoryMovementQualificationTest", "p1PostgresMovementAppendFailureRestoresBalanceAndRetry"),
        ("InventoryTransferStocktakeQualificationTest", "p1PostgresSecondTransferLegAndStocktakeAppendFailureAreAtomic"),
        ("QrWarehouseHandoverQualificationTest", "p1PostgresHandoverSalesAndInventoryAppendFailureRollsBackBothDomains"),
        # MVP six-pack gates: require named cases from real PostgreSQL XML.
        # SELLER-EDIT-R0 preparation: identity, tenant, revoke and catalog CAS.
        # Warehouse-scope denial and both commit-order races are P0 blockers
        # for any future tenant employee stock upload; these are SERVICE cases.
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0ReceiptAndCorrectionRequireAssignedWarehouseDespiteTenantGrants"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0WarehouseScopeAndRoleRevocationBothBlockNewInventoryWrites"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0AllInventoryMutationsRespectWarehouseAssignment"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0ForeignTenantWarehouseAndSkuCannotBeUsedWithOwnGrants"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0PostgresAdmittedReceiptCommitsBeforeWarehouseScopeRevocation"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0PostgresScopeRevocationCommitsBeforeReceiptWithZeroLedger"),
        ("SellerWarehouseScopeR0QualificationTest",
         "sellerR0PostgresRoleRevocationCommitsBeforeReceiptWithZeroLedger"),
        ("StorefrontManagementQualificationTest",
         "sellerR0PgPriceUpdateCommitsBeforeRoleRevokeKeepsOneRevision"),
        ("StorefrontManagementQualificationTest",
         "sellerR0PgRoleRevokeCommitsBeforePriceUpdateWithoutHistory"),
        # Cryptographic access-token purpose -> verified RM user -> tenant RBAC
        # -> actual CATALOG write; these cases must run on real PostgreSQL.
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0RealBearerSubCannotBeOverriddenByActorOrTenantClaims"),
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0SignedIdRefreshWrongPurposeAndBadJwtNeverMintActor"),
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0RoleRevokedAfterSignedTokenAndTenantSelectionDeniesWrite"),
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0MembershipSuspendedAfterBearerBlocksSelectAndMutation"),
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0SuspendedAccountRejectsExistingAndFreshBearer"),
        ("IamSellerAuthenticatedTenantAdmissionQualificationTest",
         "iamSellerR0TenantSuspendedAfterAccessTokenDeniesCurrentSelectionAndWrite"),
        # Keep preparatory coverage mandatory without enabling XLSX imports.
        ("CatalogQualificationTest",
         "sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants"),
        ("CatalogQualificationTest",
         "sellerEditR0RevokedPriceGrantCannotAppendAnotherRevision"),
        ("CatalogQualificationTest",
         "sellerEditR0PostgresTwoEditorsOneCatalogPriceRevisionWins"),
        ("CatalogQualificationTest",
         "sellerEditR1SplitEmployeeGrantsPreserveCatalogVersionsAndImmutablePriceHistory"),
        ("StorefrontManagementQualificationTest",
         "sellerEditR1EmployeePriceAndPublisherRolesCannotRewriteCommittedOrders"),
        ("StorefrontManagementQualificationTest",
         "sellerEditR1CatalogPriceAndSellerOfferPriceHaveIndependentHistories"),
        ("PublishedQrCheckoutQualificationTest",
         "qrMvpVerifiedListCheckoutCreatesOneBuyerOwnedOrder"),
        ("PublishedQrCheckoutQualificationTest",
         "qrMvpAnonymousAndUnverifiedEmailCannotCreateNewOrder"),
        ("PublishedQrCheckoutQualificationTest",
         "qrMvpSuspendOrDeleteVersusCheckoutBothCommitOrders"),
        ("CommerceCurrencyAdmissionQualificationTest",
         "curc01MissingPolicyRejectsCheckoutWithoutSideEffects"),
        ("CommerceCurrencyAdmissionQualificationTest",
         "curc03UsdPublishedLegacyOfferRejectedWithoutOrder"),
        ("CommerceCurrencyAdmissionQualificationTest",
         "curc06PostgresPolicyChangeVsCheckoutLinearizes"),
        ("CommerceCurrencyAdmissionQualificationTest",
         "curc10PostgresThreeWayCheckoutPriceAndPolicyRaceIsAtomic"),
        ("MvpServiceCurrencyStartupQualificationTest",
         "mvpW2StrictServiceModeCannotStartWithPublicCurrencyAdmissionDisabled"),
        ("MvpServiceWarehouseAdmissionQualificationTest",
         "mvpW3StrictWarehouseAssignmentRequiredForConfirmAndFulfill"),
        ("MvpServiceWarehouseAdmissionQualificationTest",
         "mvpW3ReleaseCannotUseTenantGrantAfterWarehouseScopeRevocation"),
        ("BusMvpServiceJourneyQualificationTest",
         "busMvpJ1OrganizationEmployeeCustomerTaskSkuOrderStockHistoryPg"),
        ("QrMvpServiceJourneyQualificationTest",
         "qrMvpJ1VerifiedListPriceToHandoverAndRestockPg"),
        ("QrMvpServiceJourneyQualificationTest",
         "qrMvpJ1NegotiatedPriceToHandoverAndQuarantinePg"),
        ("InventoryReservationQualificationTest", "reservationReleaseAndIdempotentReplay"),
        ("OrganizationLocationQueryQualificationTest", "paginationAndFiltersUseTenantBoundary"),
        ("KmsPersistedRoundTripTest", "persistedEnvelopeRestoresUsingFreshCryptoInstance"),
        ("KmsDeploymentGuardTest", "urR34DeploymentConfigurationAcceptsPairedLifecycleFlags"),
        # KMS MVP paired maintenance activation requires actual PostgreSQL service evidence.
        ("KmsFencedJobQualificationTest", "expiredOldWorkerCannotCommitAfterSuccessorAcquiresLease"),
        ("KmsFencedJobQualificationTest", "concurrentAcquireElectsOnlyOneWinner"),
        ("KmsFencedJobQualificationTest", "callbackThatOutlivesItsLeaseMustRollbackBeforeCommit"),
        ("KmsKeyPromotionQualificationTest", "twoContendersCommitExactlyOnePromotion"),
        ("KmsKeyPromotionQualificationTest", "promotionWaitsForAdmittedWriterCommit"),
        ("KmsKeyPromotionQualificationTest", "promotionAndAuditAreOneAtomicCommit"),
        ("KmsRelationalReencryptionQualificationTest", "boundedRestartReplayAndTenantIsolationPg"),
        ("KmsRelationalReencryptionQualificationTest", "corruptCiphertextRollsBackEntireBatchPg"),
        ("KmsRelationalReencryptionQualificationTest", "lockedBusinessRowAbortsBatchWithoutOverwritingPg"),
        ("KmsRelationalReencryptionQualificationTest", "completeMaintenanceResumesFromDatabasePg"),
        ("KmsRelationalReencryptionQualificationTest", "archiveOnlyAfterMigrationAndReuseSlotPg"),
        ("SalesInventoryRbacQualificationTest", "urR32SalesConfirmDenyPreservesOrderReservationAndStatusHistory"),
        ("SalesInventoryRbacQualificationTest", "b22a2PostgresCanonicalFailureRollsBackEverySalesTransition"),
        ("SalesInventoryRbacQualificationTest", "r13PostgresCancelVsFulfillRaceHasExactlyOneTerminalOutcome"),
        ("SalesInventoryRbacQualificationTest", "urR32InventoryGrantRevokeAndForeignActorPreserveLedger"),
        ("CrmR1aQualificationTest", "urR32CrmWriterRevocationAndForeignTenantLeaveCustomerLedgerUnchanged"),
        ("CrmR1aQualificationTest", "crmFinalPgConsentBeforeCustomerArchive"),
        ("CrmR1aQualificationTest", "crmFinalPgCustomerArchiveBeforeConsent"),
        ("CrmR1aQualificationTest", "crmFinalPgConsentBeforeContactArchive"),
        ("CrmR1aQualificationTest", "crmFinalPgContactArchiveBeforeConsent"),
        ("CrmR1aQualificationTest", "crmFinalUnsubscribeCategoryAndMailboxIsolation"),
        ("CrmR1aQualificationTest", "crmFinalUnsubscribeArchivedAndOldLinkReplay"),
        ("CrmR1aQualificationTest", "crmFinalUnsubscribeOneClickHttp"),
        ("CrmR1aQualificationTest", "crmFinalEmailChangeInvalidatesOldGrantsAndPreservesHistory"),
        ("CrmR1aQualificationTest", "crmFinalEmailChangeRollbackPreservesConsentAndCapability"),
        ("CrmR1aQualificationTest", "crmFinalPreferenceCapabilityScopeAndEligibility"),
        ("CrmR1aQualificationTest", "crmFinalPreferencesHttpOnlyRevokes"),
        ("CrmR1aQualificationTest", "crmFinalListUnsubscribeIndicatorsAreCurrentAndTenantScoped"),
        ("CrmR1aQualificationTest", "crmFinalProfileVersionsAndMetadataSupportEditWithoutListReload"),
        ("CrmInteractionQualificationTest", "crmSvc01CustomerContactInteractionAndContractJourneyPersistsAcrossReads"),
        ("CrmInteractionQualificationTest", "crmSvc03ReadonlyEmployeeCannotCompleteOrReadAfterPermissionRevoke"),
        ("CrmInteractionQualificationTest", "crmSvc04ConsentLifecycleRevocationOverridesGrantWithoutDuplicateEvents"),
        ("CrmInteractionQualificationTest", "crmSvc05CustomerArchiveContractGuardAndRestorePreserveTimeline"),
        ("CrmInteractionQualificationTest", "crm99ArchivedContactAndParentNeverRemainCommunicationEligible"),
        ("CrmInteractionQualificationTest", "crm99ForeignAndSuspendedAssigneeProduceZeroInteractionSideEffects"),
        ("FilesR10bQualificationTest", "urR32FilesTenantAndRevocationNeverPromoteUnapprovedBytes"),
        ("FilesR10bQualificationTest", "crmAvatarVisibilityAndReplacementReusePrivateFileLifecycle"),
        ("OrganizationLocationLifecycleQualificationTest", "urR32OrganizationLocationGrantRevocationAndForeignTenantHaveZeroEffects"),
        ("TenantRbacRevocationQualificationTest", "activeCommandCompletesBeforeConcurrentRevocationCommits"),
        ("TenantRbacRevocationQualificationTest", "commandCannotProceedUntilEarlierRevocationCommits"),
        ("CommercialCoreE2EQualificationTest", "postgresSec09SuspendCommitsBeforeCheckoutMustFailWithoutOrderEffects"),
        ("CommercialCoreE2EQualificationTest", "postgresSec09CheckoutCommitsBeforeSuspendKeepsOneAcceptedSnapshot"),
        ("InventoryTransferStocktakeQualificationTest", "urR33PostgresTransferCommitsBeforeReconciliationSnapshot"),
        ("InventoryTransferStocktakeQualificationTest", "urR33PostgresReconciliationSnapshotCommitsBeforeTransferVisibility"),
        ("InventoryTransferStocktakeQualificationTest", "durableReconciliationRollbackDoesNotAdvanceCursorOrPersistFindings"),
        ("InventoryTransferStocktakeQualificationTest", "transferWritesExactlyTwoLegsAndReplaysWithoutDuplicateBalances"),
        ("R4FirstTenantOnboardingQualificationTest", "verifiedEmailFirstTenantIsAtomicAndExactRetryIsIdempotent"),
        ("R4FirstTenantOnboardingQualificationTest", "unverifiedEmailSuspensionAndForeignTenantRejectWithoutWrites"),
        ("R4FirstTenantOnboardingQualificationTest", "concurrentFirstTenantRequestsProduceOneOwnerAndNoOrphanRows"),
        ("R4LocalJwksIntegrationQualificationTest", "localJwksFetchVerifiesSignatureIssuerAudienceExpirySubjectAndRejectsForeignKey"),
        ("UserRoleMatrixR31QualificationTest", "urR31AllFiveMembershipRolesHaveFallbackReadButNoImplicitWrite"),
        ("UserRoleMatrixR31QualificationTest", "urR31ExplicitGrantsAuthorizeEachRoleAndRevocationFencesNextCommand"),
        ("UserRoleMatrixR31QualificationTest", "urR31TenantAAndBEnforceIndependentGrantsAndNoForeignWrites"),
        ("UserRoleMatrixR31QualificationTest", "urR31DualTenantMemberHasDifferentPermissionsAndRevocationIsLocal"),
        ("UserRoleMatrixR31QualificationTest", "urR31SuspendedActorAndMembershipCannotWriteDespiteExistingGrant"),
        ("UserRoleMatrixR31QualificationTest", "urR31UnassignedStaffAndMissingActorAreDeniedWithoutSideEffects"),
        ("CommercialCoreE2EQualificationTest",
         "postgresSec09SuspendCommitsBeforeCheckoutMustFailWithoutOrderEffects"),
        ("CommercialCoreE2EQualificationTest",
         "postgresSec09CheckoutCommitsBeforeSuspendKeepsOneAcceptedSnapshot"),
        ("InventoryTransferStocktakeQualificationTest",
         "postgresInv16ConcurrentAdvanceCannotDoubleCommitCursorOrFindings"),
        ("InventoryTransferStocktakeQualificationTest",
         "postgresInv16DurableAdvanceAndConcurrentReceivingHaveNoFalseDrift"),
        ("InventoryTransferStocktakeQualificationTest",
         "durableReconciliationRollbackDoesNotAdvanceCursorOrPersistFindings"),
        ("InventoryTransferStocktakeQualificationTest",
         "durableReconciliationStreamsEntireLedgerBeyondFiveHundredMovements"),
    },
    "rustfs-real-infra-e2e-surefire": {
        ("RustFsRealClamAvE2ETest",
         "realClamdRespondsCleanInfectedAndFailClosedForUnavailableEndpoint"),
    },
}

# Existing full PostgreSQL artifact is the mandatory exact-SHA admission source.
# Retain all legacy case requirements and add the complete seller contract.
REQUIRED_CASES["kms-postgres-surefire"].update(SELLER_EDIT_CASES)

class SafeArtifactRedirect(urllib.request.HTTPRedirectHandler):
    """Do not forward the GitHub token to an artifact storage redirect host."""
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected is not None and (
                urllib.parse.urlsplit(req.full_url).netloc
                != urllib.parse.urlsplit(newurl).netloc):
            redirected.remove_header("Authorization")
        return redirected

def api(url, token):
    req = urllib.request.Request(
        url, headers={"Authorization": "Bearer " + token,
                      "Accept": "application/vnd.github+json",
                      "X-GitHub-Api-Version": "2022-11-28"})
    with urllib.request.build_opener(SafeArtifactRedirect()).open(req, timeout=60) as response:
        return response.read()

def verify():
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    sha = os.environ["GITHUB_SHA"]
    repo = os.environ["GITHUB_REPOSITORY"]
    token = os.environ["GH_TOKEN"]
    problems = []
    if manifest.get("sha") != sha or manifest.get("repository") != repo:
        problems.append("SHA/repository mismatch")
    gates = manifest.get("required", [])
    sharded_pg = manifest.get("evidenceProtocol") == SHARDED_PG_PROTOCOL
    single_pg = sharded_pg or manifest.get("evidenceProtocol") == SINGLE_PG_PROTOCOL
    physical_required = dict(REQUIRED)
    if single_pg:
        physical_required[RET04_WORKFLOW] = tuple(a for a in REQUIRED[RET04_WORKFLOW] if a != "qr07-full-pg-{sha}")
    single_pg_proof = None
    if len(gates) != len(REQUIRED) or {g.get("name") for g in gates} != set(REQUIRED):
        problems.append("Missing/duplicate mandatory workflows")
    digest = hashlib.sha256()
    migrations = sorted((ROOT / "src/main/resources/db/changelog").rglob("*.sql"))
    if not migrations:
        problems.append("No Liquibase SQL migration files")
    for f in migrations:
        digest.update(f.relative_to(ROOT).as_posix().encode() + b"\0")
        digest.update(hashlib.sha256(f.read_bytes()).digest())
    manifest["migrationFingerprint"] = {
        "algorithm": "sha256:path-and-content",
        "sha256": digest.hexdigest(), "fileCount": len(migrations)}
    total = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    passed_cases = {}  # strictly validated PostgreSQL artifact cases
    full_passes = {}
    full_skips = []
    class_identities = {}
    ret04_artifacts = {}
    manifest["returns0300PopulatedUpgrade"] = {"status": "HOLD", "sha": sha}
    manifest["ret04DurableQualification"] = {"status": "HOLD", "sha": sha,
        "mappingVerdict": "SUPPORTING_PARTIAL", "productionAdmission": "HOLD"}
    seen_artifact_ids = set()
    for gate in gates:
        name = gate.get("name")
        if gate.get("sha") != sha or gate.get("status") != "completed" or gate.get("conclusion") != "success":
            problems.append(f"{name}: not successful on same SHA")
            continue
        attempt = gate.get("run_attempt")
        if type(attempt) is not int or attempt < 1:
            problems.append(f"{name}: invalid attempt identity")
            continue
        jobs = gate.get("jobs", [])
        if not jobs or any(j.get("conclusion") != "success" for j in jobs):
            problems.append(f"{name}: missing/failed jobs")
        expected_artifact_templates = physical_required.get(name)
        expected_artifacts = tuple(a.replace("{sha}", sha) for a in expected_artifact_templates) if expected_artifact_templates else ()
        if not expected_artifacts:
            problems.append(f"{name}: missing expected artifact configuration")
            continue
        artifacts = gate.get("artifacts", [])
        if len(artifacts) != len(expected_artifacts) or {
                item.get("name") for item in artifacts} != set(expected_artifacts):
            problems.append(f"{name}: missing/duplicate artifact declarations")
        gate["verifiedArtifacts"] = []
        discovered_suites = {}
        for artifact_name in expected_artifacts:
            artifact = next((item for item in artifacts
                             if item.get("name") == artifact_name), None)
            if not artifact or not isinstance(artifact.get("id"), int):
                problems.append(f"{name}: {artifact_name} unavailable")
                continue
            try:
                if artifact["id"] in seen_artifact_ids:
                    raise ValueError("Duplicate artifact ID across mandatory gates")
                seen_artifact_ids.add(artifact["id"])
                published = artifact_name if attempt == 1 else f"{artifact_name}-attempt-{attempt}"
                if artifact.get("publishedName") != published:
                    raise ValueError("Artifact attempt binding mismatch")
                data = api(f"https://api.github.com/repos/{repo}/actions/artifacts/{artifact['id']}/zip", token)
                if artifact.get("digest") != "sha256:" + hashlib.sha256(data).hexdigest():
                    raise ValueError("Artifact archive digest mismatch")
                archive = zipfile.ZipFile(BytesIO(data))
                if name == RET04_WORKFLOW and artifact_name == "returns-0300-upgrade-" + sha:
                    upgrade = verify_upgrade_archive(archive, sha)
                    accepted = dict(upgrade, artifactId=artifact["id"],
                                    artifactSha256=hashlib.sha256(data).hexdigest())
                    manifest["returns0300PopulatedUpgrade"] = accepted
                    gate["verifiedArtifacts"].append({
                        "name": artifact_name, "id": artifact["id"],
                        "sha256": accepted["artifactSha256"], "populatedUpgrade": accepted,
                    })
                    # Historical seed XML is never current-SHA business proof.
                    continue
                xmls = [n for n in archive.namelist() if n.endswith(".xml") and
                        Path(n).name.startswith("TEST-")]
                if not xmls:
                    raise ValueError("No Surefire TEST-*.xml files")
                if artifact_name == "rm-intelligence-populated-seal-" + sha:
                    before = archive.read("before.txt")
                    after = archive.read("after.txt")
                    if not before.strip() or before != after:
                        raise ValueError("Populated seal before/after evidence mismatch")
                    baseline = ET.fromstring(archive.read("baseline.xml"))
                    if (baseline.tag != "testsuite" or
                            baseline.get("name", "").rsplit(".", 1)[-1] != "BusMvpServiceJourneyQualificationTest" or
                            baseline.get("tests") != "1" or any(baseline.get(k) != "0" for k in ("errors", "failures", "skipped")) or
                            [c.get("name") for c in baseline.findall("testcase")] !=
                            ["busMvpJ1OrganizationEmployeeCustomerTaskSkuOrderStockHistoryPg"] or
                            any(c.find(tag) is not None for c in baseline.findall("testcase") for tag in ("failure", "error", "skipped"))):
                        raise ValueError("Invalid pre-0181 baseline evidence")
                    for filename in ("RM-B2-1R-POPULATED-SEAL-SEED.sql", "RM-B2-1R-POPULATED-SEAL-SNAPSHOT.sql", "RM-B2-1R-POPULATED-SEAL-VERIFY.sql"):
                        if archive.read(filename) != (ROOT / "docs/operations" / filename).read_bytes():
                            raise ValueError("Populated seal probe drift: " + filename)
                # Independently re-run SQL verifiers on raw QR evidence. The
                # source artifact PASS and test labels alone are insufficient.
                ret04_verified = None
                if single_pg and artifact_name == "kms-postgres-surefire":
                    if sharded_pg:
                        from rm_ci_pg_canonical_shards import verify as verify_sharded
                        prefix = f"https://api.github.com/repos/{repo}"
                        single_pg_proof = verify_sharded(
                            data, sha, gate, artifact,
                            lambda p: json.loads(api("https://api.github.com" + p, token)),
                            lambda aid: api(prefix + f"/actions/artifacts/{aid}/zip", token))
                    else:
                        single_pg_proof = verify_canonical_archive(data, sha, gate, artifact)
                    ret04_verified = verify_full_archive(archive, sha)
                if name == RET04_WORKFLOW:
                    if artifact_name == "qr07-r0-r1-" + sha:
                        ret04_verified = verify_target_archive(archive, sha)
                    elif artifact_name == "qr07-full-pg-" + sha:
                        ret04_verified = verify_full_archive(archive, sha)
                    else:
                        raise ValueError("Unknown RET04 artifact")
                counts = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
                skipped_cases = []
                executed_cases = set()
                qualified_cases = set()
                qualified_skips = []
                artifact_classes = {}
                for member in xmls:
                    suite_root = ET.fromstring(archive.read(member))
                    if suite_root.tag != "testsuite":
                        raise ValueError(f"Unexpected XML root in {member}")
                    full_suite = suite_root.get("name", "")
                    suite = full_suite.split(".")[-1]
                    artifact_classes.setdefault(suite, set()).add(full_suite)
                    if not suite:
                        raise ValueError(f"Unnamed test suite in {member}")
                    values = {}
                    for key in counts:
                        value = int(suite_root.attrib.get(key, "-1"))
                        if value < 0:
                            raise ValueError(f"Missing or invalid {key} in {member}")
                        values[key] = value
                        counts[key] += value
                    cases = suite_root.findall("testcase")
                    actual = {"tests": len(cases), "failures": 0, "errors": 0, "skipped": 0}
                    seen_case_names = set()
                    for case in cases:
                        case_name = case.get("name")
                        if not case_name or case_name in seen_case_names:
                            raise ValueError(f"Unnamed or duplicate testcase in {member}: {case_name}")
                        seen_case_names.add(case_name)
                        outcomes = [kind for kind in ("failure", "error", "skipped")
                                    if case.find(kind) is not None]
                        if len(outcomes) > 1:
                            raise ValueError(f"Conflicting testcase outcomes in {member}: {case_name}")
                        if outcomes:
                            actual[{"failure": "failures", "error": "errors", "skipped": "skipped"}[outcomes[0]]] += 1
                        else:
                            executed_cases.add((suite, case_name))
                            qualified_cases.add((full_suite, case_name))
                        skip = case.find("skipped")
                        if skip is not None:
                            qualified_skips.append((full_suite, case_name, skip.get("message") or skip.text or "UNSPECIFIED"))
                            skipped_cases.append({
                                "suite": suite, "test": case.get("name"),
                                "reason": skip.get("message") or skip.text or "UNSPECIFIED"
                            })
                    if actual != values:
                        raise ValueError(f"Surefire testcase counters mismatch in {member}: declared {values}, actual {actual}")
                    group = discovered_suites.setdefault(suite, {"tests": 0, "skipped": 0})
                    group["tests"] += values["tests"]
                    group["skipped"] += values["skipped"]
                required_cases = REQUIRED_CASES.get(artifact_name, REQUIRED_CASES.get(artifact_name.replace(sha, "{sha}"), set()))
                if single_pg and artifact_name == "kms-postgres-surefire":
                    # Logical coverage contracts share one physical execution.
                    required_cases = required_cases | REQUIRED_CASES["qr07-full-pg-{sha}"]
                if artifact_name.startswith(("rm-intelligence-", "rm-mvp-w25-strict-pg-")) and counts["skipped"]:
                    problems.append(f"{artifact_name}: canonical qualification may not skip cases")
                if artifact_name.startswith(("rm-task-h2-", "rm-task-postgresql-", "rm-task-r32a-populated-pg-")):
                    problems.extend(task_evidence_errors(artifact_name, counts, executed_cases, skipped_cases))
                if artifact_name.startswith("rm-task-t00-postgresql-"):
                    required_cases = {
                        ("CrmInteractionQualificationTest", name) for name in (
                            "t00CancellationEventHasCanonicalIdentityAndSingleRevision",
                            "t00OuterTransactionRollbackRemovesCancellationAndSourceEvent",
                            "t00CancellationIntentPortCannotRunOutsideCrmTransaction",
                            "t00PgConcurrentCancellationCreatesExactlyOneCanonicalEvent",
                            "t00PgActorSuspensionCommitsBeforeCancellationDeniesWithoutEvent",
                            "t00PgCancellationCommitsBeforeActorSuspensionPreservesOneEvent",
                            "t00PgCanonicalEventIdentityAndPrecisionAreStoredExactly",
                            "t00PgTransactionPortReceivesPersistedCanonicalEvent",
                            "t00PgPortFailureRollsBackCancellationAndEvent",
                        )
                    }
                    if counts["tests"] != 9 or counts["skipped"] != 0:
                        problems.append(f"{artifact_name}: nine T00 PostgreSQL cases must execute without skips")
                if artifact_name == "cur-r2c-policy-pg-" + sha:
                    expected = {"FxAutoPolicySchemaPgTest": 8, "FxAutoRollingLimitEvaluatorTest": 8,
                                "FxAutoDryRunTest": 6, "FxAutoOwnerAdmissionQualificationTest": 35,
                                "TenantCurrencyPolicyQualificationTest": 14, "SkuFxSellerApprovalQualificationTest": 35}
                    actual = {suite: sum(1 for s, _ in executed_cases if s == suite) for suite in expected}
                    if actual != expected or counts != {"tests": 106, "failures": 0, "errors": 0, "skipped": 0}:
                        problems.append(f"{artifact_name}: expected 106 exact executed R2C cases; actual {actual}, {counts}")
                elif artifact_name == "cur-r2c-populated-pg-" + sha:
                    if counts != {"tests": 8, "failures": 0, "errors": 0, "skipped": 0} or sum(s == "FxAutoPolicySchemaPgTest" for s, _ in executed_cases) != 8:
                        problems.append(f"{artifact_name}: expected eight executed schema cases")
                elif artifact_name == "cur-r2c-anchor-populated-pg-" + sha:
                    if counts != {"tests": 49, "failures": 0, "errors": 0, "skipped": 0} or sum(s == "TenantCurrencyPolicyQualificationTest" for s, _ in executed_cases) != 14 or sum(s == "SkuFxSellerApprovalQualificationTest" for s, _ in executed_cases) != 35:
                        problems.append(f"{artifact_name}: expected 49 executed currency and legacy FX cases")
                elif artifact_name == "cur-r2c-revoke-populated-pg-" + sha:
                    if counts != {"tests": 35, "failures": 0, "errors": 0, "skipped": 0} or sum(s == "FxAutoOwnerAdmissionQualificationTest" for s, _ in executed_cases) != 35:
                        problems.append(f"{artifact_name}: expected 35 executed lifecycle cases")
                if artifact_name == "kms-postgres-surefire":
                    missing_full = SELLER_EDIT_FULL - qualified_cases
                    if missing_full:
                        problems.append(f"{artifact_name}: seller full-class evidence missing: {sorted(missing_full)}")
                missing_cases = required_cases - executed_cases
                if missing_cases:
                    problems.append(f"{artifact_name}: required PostgreSQL tests missing/skipped: {sorted(missing_cases)}")
                if counts["tests"] <= 0 or counts["failures"] or counts["errors"]:
                    problems.append(f"{name}: {artifact_name} empty/failing tests")
                if counts["skipped"] > counts["tests"]:
                    problems.append(f"{name}: {artifact_name} invalid skip count")
                if not missing_cases and counts["tests"] > 0 and not (
                        counts["failures"] or counts["errors"]) and counts["skipped"] <= counts["tests"]:
                    passed_cases[artifact_name] = executed_cases
                    for short, identities in artifact_classes.items():
                        class_identities.setdefault(short, set()).update(identities)
                    for key in qualified_cases:
                        full_passes.setdefault(key, set()).add(artifact_name)
                    full_skips.extend((artifact_name, cls, method, reason)
                                      for cls, method, reason in qualified_skips)
                    if single_pg and artifact_name == "kms-postgres-surefire":
                        passed_cases["qr07-full-pg-" + sha] = executed_cases
                    if ret04_verified is not None:
                        logical_name = ("qr07-full-pg-" + sha if single_pg and
                                        artifact_name == "kms-postgres-surefire" else artifact_name)
                        ret04_artifacts[logical_name] = dict(ret04_verified,
                            artifactId=artifact["id"], artifactSha256=hashlib.sha256(data).hexdigest())
                gate["verifiedArtifacts"].append({
                    "name": artifact_name, "id": artifact["id"], "sha256": hashlib.sha256(data).hexdigest(),
                    "surefire": counts, "skippedTests": skipped_cases,
                })
                for key in total:
                    total[key] += counts[key]
            except (OSError, ValueError, KeyError, TypeError, ArithmeticError, ET.ParseError, urllib.error.URLError, zipfile.BadZipFile) as exc:
                problems.append(f"{name}: {artifact_name} cannot verify evidence: {exc}")
        for suite in SUITES.get(name, ()):
            group = discovered_suites.get(suite)
            if group is None or group["tests"] <= group["skipped"]:
                problems.append(f"{name}: mandatory suite {suite} missing or entirely skipped")
        gate["suites"] = sorted(discovered_suites)
    if single_pg:
        if single_pg_proof is None or len(seen_artifact_ids) != 20:
            problems.append("Missing canonical single PG producer or physical artifact inventory mismatch")
        else:
            manifest["singlePgEvidence"] = dict(single_pg_proof, physicalArtifactCount=len(seen_artifact_ids))
            if sharded_pg:
                sources = set(single_pg_proof["sourceArtifactIds"])
                if len(sources) != 3 or sources & seen_artifact_ids:
                    problems.append("Canonical shard source artifact alias or inventory mismatch")
                else:
                    manifest["singlePgEvidence"]["totalSourceAndMandatoryArtifacts"] = len(seen_artifact_ids | sources)
    manifest["testCounts"] = total
    collisions = {short: sorted(names) for short, names in class_identities.items()
                  if len(names) > 1}
    if collisions:
        problems.append("Ambiguous short suite identifiers: " + str(collisions))

    def evidence_environment(name):
        if "h2" in name:
            return "H2"
        if name.startswith("rustfs-real-infra"):
            return "REAL_INFRA"
        if "postgres" in name or "-pg-" in name or name.startswith(("qr07-", "rm-intelligence-")):
            return "POSTGRESQL"
        return "UNCLASSIFIED"

    # A skip is not approved by a generic reason or an arbitrary alternate pass.
    # Exact TASK H2 omissions are explicitly mandated by the existing gate.
    skip_inventory = []
    for artifact_name, cls, method, reason in sorted(full_skips):
        environment = evidence_environment(artifact_name)
        alternatives = sorted(full_passes.get((cls, method), set()) - {artifact_name})
        same_environment = [a for a in alternatives
                            if evidence_environment(a) == environment and environment != "UNCLASSIFIED"]
        status = ("PASS_ELSEWHERE_SAME_ENV" if same_environment else
                  "PASS_ELSEWHERE_OTHER_ENV" if alternatives else "NO_ALTERNATIVE_PASS")
        policy = "REVIEW_REQUIRED"
        if (artifact_name.startswith("rm-task-h2-") and
                cls.rsplit(".", 1)[-1] == "TaskServiceQualificationTest" and
                method in TASK_PG_ONLY and
                "rm-task-postgresql-" + sha in alternatives):
            policy = "EXPECTED_SKIP_CONFIRMED"
        if (artifact_name == "kms-h2-surefire" and
                cls == "kz.rm.iam.BusMvpServiceJourneyQualificationTest" and
                method in {
                    "canonicalSourceAdmissionAndOwnerRollbackPg",
                    "canonicalConcurrentReplayAndRollbackPg",
                    "canonicalSourceSealingLockOrdersPg",
                    "canonicalTenantSourceCollisionPg",
                    "p2CanonicalDurableDiscoveryReplayAndBackfillPg",
                    "p3L1ProjectionParityAndLateDuplicatePg",
                    "b4RegionAndNomenclatureSnapshotsPg",
                } and "CANONICAL_POSTGRESQL_REQUIRED" in reason and
                "rm-mvp-w25-strict-pg-" + sha in alternatives):
            policy = "EXPECTED_SKIP_CONFIRMED"
        skip_inventory.append({"artifact": artifact_name, "class": cls, "method": method,
                               "reason": reason, "environment": environment,
                               "status": status, "alternativePasses": alternatives,
                               "sameEnvironmentPasses": same_environment,
                               "policyVerdict": policy})
    manifest["skipAudit"] = {
        "schema": "RM-QA-02B/v1", "sha": sha,
        "scope": "verified mandatory artifacts only; alternative execution is not skip approval",
        "classIdentityCollisions": collisions,
        "uniquePassingMethods": len(full_passes),
        "inventoryComplete": len(skip_inventory) == total["skipped"],
        "counts": {status: sum(row["status"] == status for row in skip_inventory)
                   for status in ("PASS_ELSEWHERE_SAME_ENV", "PASS_ELSEWHERE_OTHER_ENV", "NO_ALTERNATIVE_PASS")},
        "policyCounts": {status: sum(row["policyVerdict"] == status for row in skip_inventory)
                         for status in ("EXPECTED_SKIP_CONFIRMED", "REVIEW_REQUIRED")},
        "executions": skip_inventory,
    }
    target = ret04_artifacts.get("qr07-r0-r1-" + sha)
    full = ret04_artifacts.get("qr07-full-pg-" + sha)
    if target is not None and full is not None:
        manifest["ret04DurableQualification"].update({
            "status": "PG_EVIDENCE_REVERIFIED", "cases": 56,
            "target": target, "fullRegression": full,
            "scope": "SERVICE_ONLY; semantic review and production admission remain HOLD"})
    else:
        problems.append("CORE-RET-04: missing independently reverified exact-SHA target/full evidence")
    try:
        result = assess(ROOT, passed_cases, sha, admission_pass=not problems)
        manifest["functionalCoverage"] = {
            "json": "rm-r3-functional-coverage.json",
            "markdown": "rm-r3-functional-coverage.md",
            "catalogueSha256": result["catalogueSha256"],
            "summary": result["summary"],
        }
    except (ValueError, KeyError, OSError, TypeError) as exc:
        problems.append(f"RM-R3 catalogue/evidence qualification failed: {type(exc).__name__}: {exc}")
        manifest["functionalCoverage"] = {"status": "FAILED"}
    try:
        role_result = assess_role_cases(ROOT, passed_cases, sha,
                                        admission_pass=not problems)
        manifest["userRoleQualification"] = {
            "json": "rm-user-role-scenario-results.json",
            "gate": role_result["gate"],
            "mandatory": role_result["mandatory"],
            "executedPostgresql": role_result["executedPostgresql"],
            "verifiedInternal": role_result["verifiedInternal"],
            "catalogueSha256": role_result["catalogueSha256"]
        }
        if role_result["gate"] != "USER_ROLE_SERVICE_QUALIFIED":
            problems.append("UR-R3.1 mandatory service role matrix incomplete or not admitted")
    except (ValueError, KeyError, OSError, TypeError) as exc:
        problems.append(f"UR-R3.1 role evidence failed: {type(exc).__name__}: {exc}")
        manifest["userRoleQualification"] = {"gate": "HOLD"}
    # W6 is independent of earlier R3 coverage denominators. A scenario is
    # admitted only when its explicitly mapped JUnit method EXECUTED in the
    # verified PostgreSQL XML on this exact SHA, never from source names alone.
    try:
        mvp = assess_mvp_service(ROOT, passed_cases, sha, admission_pass=not problems)
        manifest["mvpServiceQualification"] = {
            "json": "rm-mvp-service-coverage.json",
            "gate": mvp["gate"],
            "missingExecution": mvp["missingExecution"],
            "semanticGaps": mvp["semanticGaps"],
            "totalCoreP0": mvp["totalCoreP0"],
            "verifiedCoreP0": mvp["verifiedCoreP0"],
            "taskAddendumTotal": mvp["taskAddendumTotal"],
            "verifiedTaskAddenda": mvp["verifiedTaskAddenda"],
            "mappingSha256": mvp["mappingSha256"],
            "uniqueExecutedMethodsMapped": mvp["uniqueExecutedMethodsMapped"],
            "ret04DurableEvidence": manifest["ret04DurableQualification"]["status"]
        }
        if mvp["missingExecution"]:
            problems.append("RM-MVP W6 missing exact-SHA PostgreSQL evidence: "
                            + str(mvp["missingExecution"]))
        if mvp["gate"] not in {"HOLD", "CORE_SERVICE_EVIDENCE_QUALIFIED"}:
            problems.append("RM-MVP W6 unexpected qualification gate")
        if mvp["gate"] == "HOLD" and not (
                mvp["semanticGaps"] or mvp["missingExecution"] or problems):
            problems.append("RM-MVP W6 unexplained qualification HOLD")
    except (ValueError, KeyError, OSError, TypeError) as exc:
        problems.append("RM-MVP W6 evidence mapping invalid: "
                        + type(exc).__name__ + ": " + str(exc))
        manifest["mvpServiceQualification"] = {"gate": "HOLD"}
    manifest["evidenceErrors"] = problems
    manifest["qa01bGate"] = "PASS" if not problems else "FAIL"
    manifest["developmentCiGate"] = manifest["qa01bGate"]
    business = manifest["mvpServiceQualification"]
    manifest["businessQualificationGate"] = (
        "PASS" if not problems and business.get("gate") == "CORE_SERVICE_EVIDENCE_QUALIFIED"
        and business.get("missingExecution") == [] and business.get("semanticGaps") == []
        and business.get("verifiedCoreP0") == business.get("totalCoreP0") == 54
        and business.get("verifiedTaskAddenda") == business.get("taskAddendumTotal") == 2
        else "HOLD")
    manifest["productionReleaseGate"] = "HOLD"
    # A passing QA evidence gate is still NOT public security/production admission.
    manifest["admission"] = "HOLD"
    MANIFEST.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps({"qa01bGate": manifest["qa01bGate"],
                      "businessQualificationGate": manifest["businessQualificationGate"],
                      "productionReleaseGate": manifest["productionReleaseGate"],
                      "semanticGapCount": len(business.get("semanticGaps", [])),
                      "tests": total, "errors": problems}, indent=2))
    return 0 if not problems else 1

if __name__ == "__main__":
    try:
        sys.exit(verify())
    except Exception as exc:
        print(f"RM-QA-01B FAIL CLOSED: {type(exc).__name__}: {exc}", file=sys.stderr)
        sys.exit(1)

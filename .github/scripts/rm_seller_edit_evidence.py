#!/usr/bin/env python3
"""Seller Edit R0/R1: shared, explicit named Surefire contract, not release admission."""
import argparse
from collections import Counter
from pathlib import Path
import xml.etree.ElementTree as ET

REQUIRED_FULL = frozenset({
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0EnforcedOwnerHasNoImplicitCatalogWriteOrPriceGrant"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgExistingOwnerCommandsCommitDraftGroupPriceAndReceiptTogether"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgExistingOwnerCommandsRollbackDraftGroupPriceReceiptAndFact"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgComposedOwnerCommitFencesConcurrentReceiptGrantRevoke"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgReceiptGrantRevokeWinsAndComposedOwnerWritesRollback"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgGlobalMovementBucketSerializesDifferentTenantsWithoutDataLeak"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0PgCatalogNumericBoundariesRejectBeforeSqlWithoutVersionChange"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0PgHistoricalCategoryAssignmentIsNotCurrentHeadFence"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgNumericReceiptTransferAndStocktakeRespectDatabaseBounds"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgOppositeBucketCompositionDeadlockRollsBackWholeVictim"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgSameBucketOrderComposesIndependentMultiSkuTransactions"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativeSessionOwnsCompositionRollbackAndRetry"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerR0PgCurrentGroupAssignmentWinsBeforeAppend"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerR0PgCurrentGroupAppendWinsAndStaleAssignmentDenied"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgPreparedBucketsPermitOppositeRowOrderWithCurrentGroupFence"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PgReceiptFenceRequiresOwningTransactionGrantScopeAndValidKeys"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativeOffboardRehireChangesMembershipFenceAndRequiresFreshGrants"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativePreparedCompositionSerializesSameTenantManualReceiptTransferAndStocktakeStart"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativePreparedCompositionWinsBeforeConcurrentOffboard"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativeConcurrentOffboardWinsBeforePreparedCompositionAndLeavesNoWrites"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativeDuplicateNormalizedSkuBothOrdersAndLateBatchRollback"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativePreparedReceiptAndSalesReservationBothOrdersPreserveStock"),
    ("kz.rm.iam.SellerNativeOwnerCompositionR0QualificationTest", "sellerR0PgNativePreparedReceiptAndStocktakePostBothOrdersFenceStaleCount"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0RevokedPriceGrantCannotAppendAnotherRevision"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR0PostgresTwoEditorsOneCatalogPriceRevisionWins"),
    ("kz.rm.catalog.CatalogQualificationTest", "sellerEditR1SplitEmployeeGrantsPreserveCatalogVersionsAndImmutablePriceHistory"),
    ("kz.rm.storefront.StorefrontManagementQualificationTest", "sellerEditR1EmployeePriceAndPublisherRolesCannotRewriteCommittedOrders"),
    ("kz.rm.storefront.StorefrontManagementQualificationTest", "sellerEditR1CatalogPriceAndSellerOfferPriceHaveIndependentHistories"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0ReceiptAndCorrectionRequireAssignedWarehouseDespiteTenantGrants"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0WarehouseScopeAndRoleRevocationBothBlockNewInventoryWrites"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0AllInventoryMutationsRespectWarehouseAssignment"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0ForeignTenantWarehouseAndSkuCannotBeUsedWithOwnGrants"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PostgresAdmittedReceiptCommitsBeforeWarehouseScopeRevocation"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PostgresScopeRevocationCommitsBeforeReceiptWithZeroLedger"),
    ("kz.rm.inventory.SellerWarehouseScopeR0QualificationTest", "sellerR0PostgresRoleRevocationCommitsBeforeReceiptWithZeroLedger"),
    ("kz.rm.storefront.StorefrontManagementQualificationTest", "sellerR0PgPriceUpdateCommitsBeforeRoleRevokeKeepsOneRevision"),
    ("kz.rm.storefront.StorefrontManagementQualificationTest", "sellerR0PgRoleRevokeCommitsBeforePriceUpdateWithoutHistory"),
})
REQUIRED_SHORT = frozenset((cls.rsplit(".", 1)[-1], name) for cls, name in REQUIRED_FULL)
if len(REQUIRED_FULL) != 38 or len(REQUIRED_SHORT) != 38:
    raise ValueError("SELLER_EDIT_CONTRACT_DRIFT")


def verify_reports(directory):
    """Only the four explicit Java suites can prove the 38 required methods.
    Every required case must occur exactly once and have no skipped/error/failure.
    Validate counters and class identity; never trust a workflow success label.
    The calling PostgreSQL job supplies the exact-SHA, real DB provenance.
    """
    expected_classes = {cls for cls, _ in REQUIRED_FULL}
    seen = Counter()
    for cls in sorted(expected_classes):
        report = Path(directory) / ("TEST-" + cls + ".xml")
        root = ET.parse(report).getroot()
        if root.tag != "testsuite" or root.get("name") != cls:
            raise ValueError("SELLER_EDIT_SUITE_IDENTITY: " + cls)
        cases = root.findall("testcase")
        actual = {"tests": len(cases), "failures": 0, "errors": 0, "skipped": 0}
        case_names = set()
        for case in cases:
            name = case.get("name")
            if not name or name in case_names or case.get("classname") != cls:
                raise ValueError("SELLER_EDIT_CASE_IDENTITY: " + cls)
            case_names.add(name)
            outcomes = [tag for tag in ("failure", "error", "skipped") if case.find(tag) is not None]
            if len(outcomes) > 1:
                raise ValueError("SELLER_EDIT_CONFLICTING_OUTCOMES: " + name)
            if outcomes:
                actual[{"failure": "failures", "error": "errors", "skipped": "skipped"}[outcomes[0]]] += 1
            if (cls, name) in REQUIRED_FULL:
                if outcomes:
                    raise ValueError("SELLER_EDIT_REQUIRED_NOT_PASS: " + name)
                seen[cls, name] += 1
        if any(int(root.get(k, "-1")) != value for k, value in actual.items()):
            raise ValueError("SELLER_EDIT_COUNTER_MISMATCH: " + cls)
        if actual["failures"] or actual["errors"]:
            raise ValueError("SELLER_EDIT_SUITE_FAILURE: " + cls)
    if set(seen) != REQUIRED_FULL or any(count != 1 for count in seen.values()):
        raise ValueError("SELLER_EDIT_MISSING_REQUIRED: " + str(sorted(REQUIRED_FULL - set(seen))))
    return len(seen)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reports", type=Path, required=True)
    args = parser.parse_args()
    count = verify_reports(args.reports)
    print(f"SELLER_EDIT_R0R1_{count}_OF_38_REAL_POSTGRESQL_EXECUTED")

"""Verify required executed cases from the existing W3 populated PG workflow.

This is bounded PostgreSQL evidence, not controller-wide AUDITED or production
admission. The enclosing workflow checks the checkout SHA and retains reports.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

REQUIRED = {
    "kz.rm.storefront.PublishedOfferQrQualificationTest": (
        "qr01bRevokeReissueAndExactRetriesProduceOneGenerationEach",
        "delayedReissueCannotCreateAnotherGenerationAfterSecondRevocation",
        "fasConcurrentReissueAndDelayedRevokeNeverAffectSuccessorPg",
        "fasHistoricalReceiptsReplayOnlyOriginalGenerationPg",
        "qr01bPostgresCommandReceiptCannotBeOverwrittenOrDeleted",
    ),
    "kz.rm.files.CatalogPublicProductMediaQualificationTest": (
        "publicHttpContractHidesRevokedAndUnprovenImages",
        "fasPublicHttpImageFollowsQrRotationAndMediaRevocation",
        "revokeDuringBinaryIoNeverEmitsPreviouslyAdmittedBytes",
        "corruptBinaryQuarantinesAdmittedDerivativeAndEmitsNothing",
    ),
    "kz.rm.storefront.StorefrontManagementQualificationTest": (
        "sellerCanCreatePublishPauseAndResumeWithAuditAndStaleCheck",
        "managementAndPublicationPermissionsAreIndependent",
        "concurrentSellerPriceUpdateAndCheckoutCannotMixCommercialSnapshot",
        "sellerR0PgPriceUpdateCommitsBeforeRoleRevokeKeepsOneRevision",
        "sellerR0PgRoleRevokeCommitsBeforePriceUpdateWithoutHistory",
        "curR1cSellerApprovedKztUsesCanonicalRevisionAndRejectsStaleApproval",
    ),
    "kz.rm.iam.IamNativeHttpQualificationTest": (
        "readyPickerOffboardingAndRehireUseNativeHttp",
        "reversePickerOffboardingAndRehireUseNativeHttp",
        "catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers",
        "fasPublicStorefrontOpenApiMatchesAnonymousHandlers",
        "exportCompleteNativeOpenApiStructuralContract",
    ),
}


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def verify(evidence, sha, run_id, attempt):
    require(re.fullmatch(r"[0-9a-f]{40}", sha), "Invalid exact SHA")
    require((evidence.parent / "exact-sha.txt").read_text().strip() == sha,
            "Populated run exact SHA mismatch")
    reports = {}
    for cls, names in REQUIRED.items():
        path = evidence / ("TEST-" + cls + ".xml")
        raw = path.read_bytes()
        suite = ET.fromstring(raw)
        require(suite.tag == "testsuite" and suite.get("name") == cls,
                f"Unexpected report identity: {cls}")
        require(int(suite.get("failures", "1")) == 0 and int(suite.get("errors", "1")) == 0,
                f"Failed suite: {cls}")
        for name in names:
            cases = [case for case in suite.findall("testcase")
                     if case.get("classname") == cls and case.get("name") == name]
            require(len(cases) == 1, f"Missing or duplicate case: {cls}#{name}")
            require(not any(cases[0].find(tag) is not None
                            for tag in ("failure", "error", "skipped")),
                    f"Nonpassing case: {cls}#{name}")
        reports[cls] = {"sha256": hashlib.sha256(raw).hexdigest(), "passedCases": list(names)}
    reconciliation = evidence / "native-openapi" / "rm-native-v1-reconciliation.json"
    raw = reconciliation.read_bytes()
    inv = json.loads(raw)
    operations = {k: v for k, v in inv["operations"].items()
                  if k.split(" ", 1)[1].startswith("/api/v1/tenants/{tenantId}/storefront")}
    require(len(operations) == 21, "Native Storefront operation inventory drift")
    result = {"schemaVersion": 1, "exactSha": sha, "runId": run_id,
              "runAttempt": attempt, "status": "PG_REQUIRED_CASES_PASSED",
              "productionAdmission": "HOLD", "businessAuditStatus": "NOT_ASSERTED",
              "requiredCases": sum(map(len, REQUIRED.values())),
              "reports": reports, "nativeRoutes": sorted(operations),
              "reconciliationSha256": hashlib.sha256(raw).hexdigest(),
              "limitations": ["Real RustFS/ClamAV public media journey not established",
                              "Historical receipt fixture is not previous-binary migration",
                              "No controller-wide AUDITED promotion"]}
    (evidence / "fas-storefront-pg-evidence.json").write_text(
        json.dumps(result, indent=2, sort_keys=True) + "\n")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--evidence", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--attempt", required=True)
    args = parser.parse_args()
    print(json.dumps(verify(args.evidence, args.sha, args.run_id, args.attempt)))

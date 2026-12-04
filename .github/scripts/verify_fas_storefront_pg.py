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


REAL_REQUIRED = {
    "kz.rm.files.StorefrontRealMediaInfrastructureE2ETest": (
        "realStorefrontMediaUsesClamdRustFsAndPublicHttp",
    ),
}
EXPECTED_NATIVE_ROUTES = frozenset([
    "GET /api/v1/tenants/{tenantId}/storefront",
    "GET /api/v1/tenants/{tenantId}/storefront/offers",
    "GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}",
    "GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context",
    "GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price-history",
    "GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr",
    "GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/status",
    "GET /api/v1/tenants/{tenantId}/storefront/{storefrontId}",
    "POST /api/v1/tenants/{tenantId}/storefront",
    "POST /api/v1/tenants/{tenantId}/storefront/offers",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/approve-kzt",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/hide",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/pause",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/publish",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/reissue",
    "POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/revoke",
    "POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/pause",
    "POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/publish",
    "PUT /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context",
    "PUT /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price"
])


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def verify(evidence, sha, run_id, attempt, real_infra=False):
    output = evidence / ("fas-storefront-real-infra-evidence.json" if real_infra
                         else "fas-storefront-pg-evidence.json")
    output.unlink(missing_ok=True)
    require(re.fullmatch(r"[0-9a-f]{40}", sha), "Invalid exact SHA")
    require(re.fullmatch(r"[1-9][0-9]*", run_id), "Invalid run ID")
    require(re.fullmatch(r"[1-9][0-9]*", attempt), "Invalid run attempt")
    sha_file = (evidence if real_infra else evidence.parent) / "exact-sha.txt"
    require(sha_file.read_text().strip() == sha, "Run exact SHA mismatch")
    required = REAL_REQUIRED if real_infra else REQUIRED
    reports = {}
    for cls, names in required.items():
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
    if real_infra:
        result = {"schemaVersion": 1, "exactSha": sha, "runId": run_id,
                  "runAttempt": attempt, "status": "REAL_INFRA_REQUIRED_CASES_PASSED",
                  "productionAdmission": "HOLD", "businessAuditStatus": "NOT_ASSERTED",
                  "requiredCases": sum(map(len, required.values())), "reports": reports,
                  "limitations": ["Seller owner-service fixture, not Native HTTP upload",
                                  "No controller-wide AUDITED promotion"]}
        output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
        return result
    reconciliation = evidence / "native-openapi" / "rm-native-v1-reconciliation.json"
    raw = reconciliation.read_bytes()
    inv = json.loads(raw)
    operations = {k: v for k, v in inv["operations"].items()
                  if k.split(" ", 1)[1].startswith("/api/v1/tenants/{tenantId}/storefront")}
    require(set(operations) == EXPECTED_NATIVE_ROUTES, "Native Storefront operation inventory drift")
    for key, row in operations.items():
        require(row.get("contractStatus") == "REVIEWED_DOCUMENT", f"Unreviewed contract: {key}")
        require(row.get("transportAdmission") == "SESSION", f"Wrong admission: {key}")
    require(inv.get("productionAdmission") == "HOLD", "Unexpected production admission")
    result = {"schemaVersion": 1, "exactSha": sha, "runId": run_id,
              "runAttempt": attempt, "status": "PG_REQUIRED_CASES_PASSED",
              "productionAdmission": "HOLD", "businessAuditStatus": "NOT_ASSERTED",
              "requiredCases": sum(map(len, REQUIRED.values())),
              "reports": reports, "nativeRoutes": sorted(operations),
              "reconciliationSha256": hashlib.sha256(raw).hexdigest(),
              "limitations": ["Real RustFS/ClamAV public media journey not established",
                              "Historical receipt fixture is not previous-binary migration",
                              "No controller-wide AUDITED promotion"]}
    output.write_text(
        json.dumps(result, indent=2, sort_keys=True) + "\n")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--evidence", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--attempt", required=True)
    parser.add_argument("--real-infra", action="store_true")
    args = parser.parse_args()
    print(json.dumps(verify(args.evidence, args.sha, args.run_id, args.attempt, args.real_infra)))

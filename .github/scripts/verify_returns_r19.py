#!/usr/bin/env python3
"""Fail closed on missing, duplicated, skipped or failed Returns evidence."""
import argparse
import json
from pathlib import Path
import xml.etree.ElementTree as ET

SERVICE = ["qr07R0CrossOrderDifferentBuyersSameKeyOneWinner","qr07R25HistoricalProofKeyCannotRotateOrMoveToAnotherReturn","qr07R2ReceptionHardCrashBeforeCommit","qr07R2ReceptionHardCrashAfterCommit","qr07R25DetailSnapshotAcrossConcurrentReviewCommit","qr07R25ProofRejectsForgeryAndRotationAndConsumesOnce"]
NATIVE = ["readyPickerOffboardingAndRehireUseNativeHttp","returnQuarantineRestockUsesNativeHttp","allNativeRoutesMatchFrozenSecurityInventoryAndCommerceOpenApi","everyNativeRouteRejectsInvalidAdmissionWithStableProblems","exportCompleteNativeOpenApiStructuralContract"]
QR = "kz.rm.sales.QrWarehouseHandoverQualificationTest"
HTTP = "kz.rm.iam.IamNativeHttpQualificationTest"
ERROR = "kz.rm.http.RmHttpErrorHandlerTest"

def verify_cases(reports, classname, names):
    root = ET.parse(reports / ("TEST-" + classname + ".xml")).getroot()
    result = []
    for name in names:
        matches = [n for n in root.iter("testcase")
                   if n.get("classname") == classname and n.get("name") == name]
        if len(matches) != 1:
            raise ValueError(f"{classname}#{name}: expected one testcase, found {len(matches)}")
        if any(matches[0].find(tag) is not None for tag in ("failure", "error", "skipped")):
            raise ValueError(f"{classname}#{name}: not a PASS")
        result.append(classname + "#" + name)
    return result

def verify_contract(path):
    actual = json.loads(path.read_text())["paths"]
    expected = json.loads(Path("docs/api/rm-native-returns-v1.openapi.json").read_text())["paths"]
    routes = [(p, verb) for p, methods in expected.items() for verb in methods]
    if len(routes) != 15:
        raise ValueError("Reviewed Returns route denominator drift")
    actual_routes = [(p, v) for p, methods in actual.items()
                     if "/returns" in p for v in methods if v in ("get", "post", "put", "delete", "patch")]
    if set(routes) != set(actual_routes):
        raise ValueError("Returns reviewed/actual route mismatch")
    for p, verb in routes:
        op = actual[p][verb]
        if op.get("x-rm-contract-status") != "REVIEWED_DOCUMENT" or op.get("x-rm-admission") != "SESSION":
            raise ValueError(f"Unreviewed Returns contract: {verb} {p}")
        if not {"200", "400", "401", "403", "409", "500", "503", "default"} <= set(op["responses"]):
            raise ValueError(f"Missing status contract: {verb} {p}")
        if p.endswith("/reception-proof"):
            if op["responses"]["200"]["headers"]["Cache-Control"]["schema"]["const"] != "no-store":
                raise ValueError("Missing no-store proof success contract")
    return len(routes)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--scope", required=True, choices=["service", "native", "upgrade-seed", "upgrade"])
    parser.add_argument("--reports", required=True, type=Path)
    parser.add_argument("--openapi", type=Path)
    args = parser.parse_args()
    if args.scope == "service":
        cases = verify_cases(args.reports, QR, SERVICE)
    elif args.scope == "native":
        cases = verify_cases(args.reports, HTTP, NATIVE)
        cases += verify_cases(args.reports, ERROR, ["commercialConflictsAreStableSafeProblems"])
    elif args.scope == "upgrade-seed":
        cases = verify_cases(args.reports, QR, ["qr07R25ProofRejectsForgeryAndRotationAndConsumesOnce"])
    else:
        cases = verify_cases(args.reports, QR, ["qr07R25HistoricalProofKeyCannotRotateOrMoveToAnotherReturn"])
    result = {"scope": args.scope, "required": len(cases), "passed": cases}
    if args.scope == "native":
        if args.openapi is None:
            raise ValueError("Native OpenAPI export required")
        result["reviewedRoutes"] = verify_contract(args.openapi)
    print(json.dumps(result, indent=2))

if __name__ == "__main__":
    main()

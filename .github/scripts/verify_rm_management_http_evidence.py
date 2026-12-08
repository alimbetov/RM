"""Fail-closed operation evidence from successful owner testcases, not suite output."""
import json
import re
from pathlib import Path

METHODS = {"get", "post", "put", "patch", "delete"}
FAILURES = {"skipped", "error", "failure", "flakyFailure", "flakyError", "rerunFailure", "rerunError"}
DOMAINS = (
    ("rm-native-report-jobs-v1.staged.openapi.json", "kz.rm.iam.NativeReportManagementHttpQualificationTest",
     "candidateReportManagementHttpLifecyclePg", 5),
    ("rm-native-evt-management-v1.staged.openapi.json", "kz.rm.evt.AuthorizedPlacedPreviewQualificationTest",
     "candidatePolicyManagementHttpLifecyclePg", 8),
)

def require(condition, message):
    if not condition:
        raise ValueError(message)

def qualify(spec, case, class_name, test_name, count):
    require(spec.get("x-rm-admission") == "HOLD", "Expected staged contract")
    require(case.get("classname") == class_name and case.get("name") == test_name, "Wrong testcase identity")
    require(not any(case.find(tag) is not None for tag in FAILURES), "Testcase did not pass cleanly")
    expected = {}
    for path, methods in spec["paths"].items():
        for method, operation in methods.items():
            if method not in METHODS:
                continue
            op = operation["operationId"]
            require(op not in expected, "Duplicate operationId")
            expected[op] = (method.upper(), path)
    require(len(expected) == count, "Operation inventory mismatch")
    # Only the owning testcase's stdout is accepted. No stderr, suite stdout,
    # arbitrary XML fields or substring matches.
    out = "\n".join(node.text or "" for node in case.findall("system-out"))
    markers = re.findall(r"(?m)^RM-MGMT-HTTP ([A-Za-z0-9_]+)[ \t]*\r?$", out)
    require(len(markers) == len(set(markers)) and set(markers) == set(expected), "Missing, duplicate or unexpected operation marker")
    return {op: {"method": method, "path": path, "testClass": class_name, "testMethod": test_name,
                 "result": "PASS", "scope": "CANDIDATE_MOCKMVC_POSTGRESQL_ONLY"}
            for op, (method, path) in expected.items()}

def collect(spec_dir, cases):
    result = {}
    for file, class_name, test_name, count in DOMAINS:
        matching = [c for c in cases if c.get("classname") == class_name and c.get("name") == test_name]
        require(len(matching) == 1, "Missing or duplicate testcase")
        ops = qualify(json.loads((Path(spec_dir) / file).read_text()), matching[0], class_name, test_name, count)
        require(not (result.keys() & ops.keys()), "Cross-domain duplicate operationId")
        result.update(ops)
    require(len(result) == 13, "Expected 13 operations")
    return result

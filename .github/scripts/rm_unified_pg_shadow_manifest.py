#!/usr/bin/env python3
"""Seal shadow evidence only; never authorizes release, reuse or gate substitution."""
import argparse
from collections import Counter
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET

BAD = {"failure", "error", "flakyFailure", "flakyError", "rerunFailure", "rerunError"}
REQUIRED = (
    "qr07-full-pg/console.log",
    "qr07-full-pg/exact-sha.txt",
    "qr07-full-pg/native-openapi/rm-native-v1-reconciliation.json",
    "qr07-full-pg/native-openapi/rm-native-v1-review.json",
    "qr07-full-pg/native-openapi/rm-native-v1-source-candidates.json",
    "qr07-full-pg/native-openapi/rm-native-v1.openapi.json",
    "qr07-full-pg/returns-r19-native.json",
)
def require(ok, message):
    if not ok:
        raise ValueError(message)

def sha256(data):
    return hashlib.sha256(data).hexdigest()

def inspect_reports(root):
    cases = Counter()
    suites = set()
    for path in sorted(root.glob("TEST-*.xml")):
        tree = ET.parse(path).getroot()
        suite = tree.get("name")
        require(tree.tag == "testsuite" and suite and suite not in suites, "Invalid or duplicate suite: " + str(path))
        suites.add(suite)
        nodes = tree.findall("testcase")
        require(nodes and tree.get("tests") == str(len(nodes)), "Invalid testcase count: " + suite)
        require(tree.get("failures") == tree.get("errors") == "0", "Failed suite: " + suite)
        require(tree.get("skipped") == str(sum(n.find("skipped") is not None for n in nodes)), "Invalid skip count: " + suite)
        for n in nodes:
            require(n.get("classname") and n.get("name"), "Unnamed case")
            require(not any(c.tag in BAD for c in n), "Failed/flaky/rerun case: " + n.get("name"))
            cases[(n.get("classname"), n.get("name"), "skipped" if n.find("skipped") is not None else "pass")] += 1
    require(suites and cases, "No Surefire evidence")
    canonical = json.dumps(sorted([*k, v] for k, v in cases.items()), separators=(",", ":"), ensure_ascii=False).encode()
    return {"suites": len(suites), "executions": sum(cases.values()),
            "passed": sum(v for k, v in cases.items() if k[2] == "pass"),
            "skipped": sum(v for k, v in cases.items() if k[2] == "skipped"),
            "identityOutcomeSha256": sha256(canonical)}

def seal(target, sha, repository, run, attempt):
    require(re.fullmatch(r"[0-9a-f]{40}", sha) and repository == "alimbetov/RM", "Invalid repository/SHA")
    require(run.isdecimal() and int(run) > 0 and attempt.isdecimal() and int(attempt) > 0, "Invalid run/attempt")
    for name in REQUIRED:
        path = target / name
        require(path.is_file() and not path.is_symlink() and path.stat().st_size > 0, "Missing/empty required artifact: " + name)
    require((target / REQUIRED[1]).read_text().strip() == sha, "Evidence SHA mismatch")
    counts = inspect_reports(target / "surefire-reports")
    files = {}
    for folder in ("surefire-reports", "qr07-full-pg"):
        for path in sorted((target / folder).rglob("*")):
            require(not path.is_symlink(), "Symlink forbidden: " + str(path))
            if path.is_file():
                files[path.relative_to(target).as_posix()] = sha256(path.read_bytes())
    return {"schema": "RM-CI-UNIFIED-PG-SHADOW/v1", "repository": repository, "sha": sha,
            "runId": run, "runAttempt": attempt, "status": "SHADOW_CANDIDATE_COMPLETE",
            "admission": "NOT_ADMITTED", "reuse": "FORBIDDEN", "testCounts": counts, "files": files}

class SelfTest(unittest.TestCase):
    def fixture(self, root, case='<testcase classname="C" name="m"/>', skipped="0", tests="1"):
        reports = root / "surefire-reports"
        reports.mkdir()
        (reports / "TEST-C.xml").write_text('<testsuite name="C" tests="' + tests + '" failures="0" errors="0" skipped="' + skipped + '">' + case + '</testsuite>')
        for name in REQUIRED:
            p = root / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text("a"*40 if name == REQUIRED[1] else "{}")
    def test_valid(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root)
            m = seal(root, "a"*40, "alimbetov/RM", "1", "1")
            self.assertEqual(m["admission"], "NOT_ADMITTED")
            self.assertEqual(m["testCounts"]["passed"], 1)
            self.assertEqual(len(m["files"]), 8)
    def test_missing_artifact(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root)
            (root / REQUIRED[-1]).unlink()
            with self.assertRaises(ValueError):
                seal(root, "a"*40, "alimbetov/RM", "1", "1")
    def test_wrong_sha(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root)
            with self.assertRaises(ValueError):
                seal(root, "b"*40, "alimbetov/RM", "1", "1")
    def test_flaky_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root, '<testcase classname="C" name="m"><flakyFailure/></testcase>')
            with self.assertRaises(ValueError):
                inspect_reports(root / "surefire-reports")
    def test_count_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root, tests="2")
            with self.assertRaises(ValueError):
                inspect_reports(root / "surefire-reports")
    def test_skip_retained(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            self.fixture(root, '<testcase classname="C" name="m"><skipped/></testcase>', skipped="1")
            self.assertEqual(inspect_reports(root / "surefire-reports")["skipped"], 1)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--target", type=Path)
    args = parser.parse_args()
    if args.self_test:
        result = unittest.TextTestRunner(verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(SelfTest))
        return 0 if result.wasSuccessful() else 1
    if args.target is None:
        parser.error("--target required")
    manifest = seal(args.target, os.environ["GITHUB_SHA"], os.environ["GITHUB_REPOSITORY"],
                    os.environ["GITHUB_RUN_ID"], os.environ["GITHUB_RUN_ATTEMPT"])
    output = args.target / "rm-unified-pg-shadow-manifest.json"
    output.write_text(json.dumps(manifest, indent=2) + "\n")
    print("SHADOW_CANDIDATE_COMPLETE_NOT_ADMITTED", manifest["testCounts"])
    return 0

if __name__ == "__main__":
    raise SystemExit(main())

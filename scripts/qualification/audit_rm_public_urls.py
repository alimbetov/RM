#!/usr/bin/env python3
"""Inventory URL construction; reject newly introduced production violations."""
import argparse
from collections import Counter
import hashlib
import io
import json
import re
import subprocess
import tarfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HTTP = re.compile(r'https?://', re.IGNORECASE)
ABSOLUTE_API = re.compile(r'https?://[^"\s]*?/api/v1(?:[/?"\s]|$)', re.IGNORECASE)
REQUEST_BASE = re.compile(r'\bServletUriComponentsBuilder\s*\.\s*from(?:CurrentRequest(?:Uri)?|Request(?:Uri)?|ContextPath|CurrentContextPath)\s*\(')
LEGACY_TEST_ORIGIN = re.compile(r'(?:"(?:--)?rm\.security\.native\.origin\s*=|"rm\.security\.native\.origin"\s*,|"RM_SECURITY_NATIVE_ORIGIN"\s*,)')
BUILDER = re.compile(r'\bUriComponentsBuilder\b')
REQUEST_ADDRESS = re.compile(r'\b(?:getRequestURL|getServerName|getServerPort|getScheme)\s*\(')
FORWARDED = re.compile(r'getHeader\s*\(\s*"(?:Host|Forwarded|X-Forwarded-(?:Host|Proto|Port|Prefix))"', re.IGNORECASE)


def inspect(relative, content, test=False):
    findings = []
    for number, line in enumerate(content.splitlines(), 1):
        rules = []
        if ABSOLUTE_API.search(line):
            rules.append(("ABSOLUTE_API", "REJECT"))
        elif HTTP.search(line):
            rules.append(("HTTP_LITERAL", "REVIEW"))
        if REQUEST_BASE.search(line):
            rules.append(("REQUEST_DERIVED_BASE", "REJECT"))
        if BUILDER.search(line):
            rules.append(("URI_BUILDER", "REVIEW"))
        if REQUEST_ADDRESS.search(line) or FORWARDED.search(line):
            rules.append(("REQUEST_ADDRESS", "REVIEW"))
        if test and LEGACY_TEST_ORIGIN.search(line):
            rules.append(("LEGACY_TEST_ORIGIN", "TEST_REJECT"))
        for rule, status in rules:
            findings.append({"file": relative, "line": number, "rule": rule,
                             "status": "TEST_REVIEW" if test and status != "TEST_REJECT" else status,
                             "_fingerprint": hashlib.sha256(line.strip().encode()).hexdigest()})
    return findings


def scan(source, test=False):
    findings = []
    source = Path(source)
    for file in sorted(source.rglob("*.java")):
        relative = file.relative_to(source).as_posix()
        if not test and relative.startswith("kz/rm/url/"):
            continue
        findings.extend(inspect(relative, file.read_text(encoding="utf-8"), test))
    return findings


def baseline_scan(ref):
    if re.fullmatch(r"[0-9a-f]{40}", ref) is None:
        raise ValueError("Baseline must be an exact Git commit SHA")
    actual = subprocess.check_output(["git", "rev-parse", ref + "^{commit}"], cwd=ROOT, text=True).strip()
    if actual != ref:
        raise ValueError("Baseline commit mismatch")
    archive = subprocess.check_output(["git", "archive", "--format=tar", ref, "src/main/java"], cwd=ROOT)
    findings = []
    with tarfile.open(fileobj=io.BytesIO(archive), mode="r:") as tar:
        for member in tar:
            if not member.isfile() or not member.name.endswith(".java"):
                continue
            relative = member.name.removeprefix("src/main/java/")
            if relative.startswith("kz/rm/url/"):
                continue
            findings.extend(inspect(relative, tar.extractfile(member).read().decode("utf-8")))
    return findings


def newly_rejected(current, baseline):
    def key(f):
        return f["file"], f["rule"], f["_fingerprint"]
    remaining = Counter(key(f) for f in baseline if f["status"] == "REJECT")
    new = []
    for finding in current:
        if finding["status"] != "REJECT":
            continue
        k = key(finding)
        if remaining[k]:
            remaining[k] -= 1
        else:
            new.append(finding)
    return new


def public_findings(findings):
    return [{k: v for k, v in f.items() if k != "_fingerprint"} for f in findings]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT / "src/main/java")
    parser.add_argument("--test-source", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--enforce", action="store_true", help="Reject every production violation and legacy test origin assignment")
    parser.add_argument("--baseline-ref")
    parser.add_argument("--enforce-new", action="store_true", help="Reject violations added after exact baseline")
    args = parser.parse_args()
    if not args.source.is_dir():
        parser.error("Source directory not found")
    if args.enforce_new and not args.baseline_ref:
        parser.error("--enforce-new requires --baseline-ref")
    if args.test_source and not args.test_source.is_dir():
        parser.error("Test source directory not found")
    findings = scan(args.source)
    tests = scan(args.test_source, test=True) if args.test_source else []
    baseline = baseline_scan(args.baseline_ref) if args.baseline_ref else []
    new = newly_rejected(findings, baseline) if args.baseline_ref else []
    report = {"findings": public_findings(findings), "reject": sum(f["status"] == "REJECT" for f in findings),
              "review": sum(f["status"] == "REVIEW" for f in findings),
              "testReview": sum(f["status"] == "TEST_REVIEW" for f in tests),
              "testReject": sum(f["status"] == "TEST_REJECT" for f in tests), "testFindings": public_findings(tests),
              "baselineRef": args.baseline_ref, "baselineReject": sum(f["status"] == "REJECT" for f in baseline),
              "newReject": len(new), "newFindings": public_findings(new)}
    serialized = json.dumps(report, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(serialized, encoding="utf-8")
    print(serialized, end="")
    return int(bool((args.enforce and (report["reject"] or report["testReject"])) or (args.enforce_new and new)))


if __name__ == "__main__":
    raise SystemExit(main())

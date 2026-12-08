#!/usr/bin/env python3
"""Inventory URL construction in Java sources without exposing literal values."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HTTP = re.compile(r'https?://', re.IGNORECASE)
ABSOLUTE_API = re.compile(r'https?://[^"\s]*?/api/v1(?:[/?"\s]|$)', re.IGNORECASE)
REQUEST_BASE = re.compile(r'\bServletUriComponentsBuilder\s*\.\s*from(?:CurrentRequest(?:Uri)?|Request(?:Uri)?|ContextPath|CurrentContextPath)\s*\(')
BUILDER = re.compile(r'\bUriComponentsBuilder\b')


def scan(source):
    findings = []
    for file in sorted(Path(source).rglob("*.java")):
        relative = file.relative_to(source).as_posix()
        if relative.startswith("kz/rm/url/"):
            continue
        for number, line in enumerate(file.read_text(encoding="utf-8").splitlines(), 1):
            rules = []
            if ABSOLUTE_API.search(line):
                rules.append(("ABSOLUTE_API", "REJECT"))
            elif HTTP.search(line):
                rules.append(("HTTP_LITERAL", "REVIEW"))
            if REQUEST_BASE.search(line):
                rules.append(("REQUEST_DERIVED_BASE", "REJECT"))
            if BUILDER.search(line):
                rules.append(("URI_BUILDER", "REVIEW"))
            for rule, status in rules:
                findings.append({"file": relative, "line": number, "rule": rule, "status": status})
    return findings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT / "src/main/java")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--enforce", action="store_true")
    args = parser.parse_args()
    if not args.source.is_dir():
        parser.error("Source directory not found")
    findings = scan(args.source)
    report = {"findings": findings, "reject": sum(f["status"] == "REJECT" for f in findings),
              "review": sum(f["status"] == "REVIEW" for f in findings)}
    serialized = json.dumps(report, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(serialized, encoding="utf-8")
    print(serialized, end="")
    return 1 if args.enforce and report["reject"] else 0


if __name__ == "__main__":
    raise SystemExit(main())

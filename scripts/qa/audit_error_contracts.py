#!/usr/bin/env python3
"""Read-only lexical discovery for RM-ERR-R1; not a Java parser or proof of coverage."""
import argparse
import json
import re
from collections import Counter
from pathlib import Path

PATTERNS = {
    "throw": re.compile(r"\bthrow\s+"),
    "or_else_throw": re.compile(r"\borElseThrow\s*\("),
    "catch": re.compile(r"\bcatch\s*\("),
    "throws_declaration_candidate": re.compile(r"\bthrows\s+"),
    "mvc_handler": re.compile(r"@(?:RestControllerAdvice|ControllerAdvice|ExceptionHandler)\b"),
    "security_boundary": re.compile(r"\b(?:AuthenticationEntryPoint|AccessDeniedHandler|exceptionHandling|authenticationEntryPoint|accessDeniedHandler)\b"),
    "message_access": re.compile(r"\b(?:getMessage|getLocalizedMessage)\s*\("),
    "http_error_candidate": re.compile(r"\b(?:ResponseStatusException|ProblemDetail|sendError|HttpStatus)\b"),
    "exception_creation": re.compile(r"\bnew\s+(?:[\w.]+\.)?[\w]+(?:Exception|Error)\s*\("),
    "exception_logging_candidate": re.compile(r"\b(?:log|logger|LOGGER)\s*\.\s*(?:error|warn)\s*\("),
}

def inventory(root):
    source = root / "src" / "main" / "java"
    if not source.is_dir():
        raise ValueError("Missing src/main/java; use repository root")
    paths = sorted(source.rglob("*.java"))
    if not paths:
        raise ValueError("No production Java sources")
    rows, modules, totals = [], {}, Counter()
    for path in paths:
        relative = path.relative_to(root).as_posix()
        parts = path.relative_to(source).parts
        module = parts[2] if len(parts) > 3 and parts[:2] == ("kz", "rm") else "_root"
        group = modules.setdefault(module, {"files": 0, "counts": Counter()})
        group["files"] += 1
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            for kind, pattern in PATTERNS.items():
                if pattern.search(line):
                    rows.append({"path": relative, "line": number, "module": module, "kind": kind})
                    totals[kind] += 1
                    group["counts"][kind] += 1
    return {"mode": "lexical_candidates_only", "files_scanned": len(paths),
            "candidate_count": len(rows), "counts": dict(totals),
            "modules": modules, "candidates": rows,
            "limitations": "Line-based matches may include comments/strings, miss multiline constructs and indirect behavior. Semantic review required."}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    args = parser.parse_args()
    try:
        result = inventory(args.root)
    except (OSError, ValueError) as exc:
        parser.exit(2, f"Inventory failed: {type(exc).__name__}\n")
    print(json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True))

if __name__ == "__main__":
    main()

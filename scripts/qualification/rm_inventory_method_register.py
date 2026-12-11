"""Exact-checkout, parse-only Java method register. No resolved call graph claim."""
import collections
import csv
import hashlib
import json
import pathlib
import subprocess
import sys

def git(*args):
    return subprocess.check_output(["git", *args])

def build(tsv, expected, sha):
    rows = list(csv.DictReader(tsv.splitlines(), delimiter="\t"))
    header = ["kind", "path", "line", "owner", "detail", "evidence"]
    if not rows or list(rows[0]) != header or any(None in r or None in r.values() for r in rows):
        raise ValueError("Malformed AST rows")
    found = collections.Counter(r["path"] for r in rows if r["kind"] == "FILE")
    if found != collections.Counter(expected):
        raise ValueError("AST file coverage mismatch: " + str((sorted(set(expected)-set(found)), sorted(set(found)-set(expected)))))
    if any(r["path"] not in expected for r in rows):
        raise ValueError("Unexpected AST row path")
    methods = []
    for r in rows:
        if r["kind"] == "METHOD":
            methods.append({"id": r["path"] + ":" + r["line"] + ":" + r["owner"], **r})
    if len({m["id"] for m in methods}) != len(methods):
        raise ValueError("Duplicate method identity")
    by_owner = collections.defaultdict(list)
    for m in methods:
        by_owner[(m["path"], m["owner"])].append(m["id"])
    hints = []
    for r in rows:
        if r["kind"] in ("CALL_HINT", "METHOD_REFERENCE_HINT", "CONSTRUCTOR_HINT", "SQL_TABLE_HINT", "TRANSACTION_ANNOTATION"):
            ids = by_owner[(r["path"], r["owner"])]
            hints.append({**r, "sourceMethodId": ids[0] if len(ids) == 1 else None,
                          "sourceBinding": "UNIQUE_DECLARATION_OWNER" if len(ids) == 1 else "CLASS_OR_AMBIGUOUS",
                          "targetResolution": "UNRESOLVED"})
    return {"schema":"RM-JAVA-METHOD-REGISTER/1", "sourceSha":sha,
            "status":"PARSED_SOURCE_ONLY", "fileCount":len(expected),
            "files":[{"path":p,"blobSha":expected[p]} for p in sorted(expected)],
            "rowCounts":dict(sorted(collections.Counter(r["kind"] for r in rows).items())),
            "types":[r for r in rows if r["kind"]=="TYPE"], "methods":methods, "hints":hints,
            "limitations":["No Java symbol attribution or dynamic dispatch resolution",
                           "No generated Lombok/MapStruct members, runtime AOP, effective transactions or SQL proof",
                           "Local class signatures may be ambiguous; source line is part of identity"]}

def main():
    if len(sys.argv) != 3:
        raise SystemExit("Usage: rm_inventory_method_register.py AST.tsv OUTPUT.json")
    if git("status", "--porcelain", "--untracked-files=no").strip():
        raise ValueError("Tracked worktree is dirty")
    root = "src/main/java/"
    expected = {}
    for entry in git("ls-tree","-r","-z","HEAD","--",root).split(b"\0"):
        if not entry:
            continue
        meta, path = entry.decode().split("\t",1)
        mode, kind, blob = meta.split()
        if kind == "blob" and path.endswith(".java"):
            expected[path[len(root):]] = blob
    raw = pathlib.Path(sys.argv[1]).read_bytes()
    obj = build(raw.decode("utf-8"), expected, git("rev-parse","HEAD").decode().strip())
    obj["astSha256"] = hashlib.sha256(raw).hexdigest()
    pathlib.Path(sys.argv[2]).write_text(json.dumps(obj, ensure_ascii=False, sort_keys=True)+"\n", encoding="utf-8")
    print(json.dumps({"sourceSha":obj["sourceSha"],"files":obj["fileCount"],"rowCounts":obj["rowCounts"]},sort_keys=True))

if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Refresh explicitly reviewed workflow blobs; never relax admission policy."""
import argparse
import copy
import json
import subprocess

from verify_rm_ci_workflow_inventory import ROOT, REGISTRY, blob, verify


def synchronize(root, registry, paths):
    selected = set(paths)
    rows = registry["workflows"]
    declared = {row["path"] for row in rows}
    actual = {p.relative_to(root).as_posix()
              for p in (root / ".github/workflows").iterdir()
              if p.is_file() and p.suffix in (".yml", ".yaml")}
    if actual != declared or len(rows) != len(declared):
        raise ValueError("Workflow set changed: explicit inventory review required")
    if not selected or len(selected) != len(paths) or not selected <= declared:
        raise ValueError("Specify unique existing workflow paths")
    hashes = {path: blob((root / path).read_bytes()) for path in declared}
    drift = {row["path"] for row in rows
             if row["reviewedBlob"] != hashes[row["path"]]}
    if selected != drift:
        raise ValueError("Explicit paths must match all workflow drift: "
                         + ", ".join(sorted(drift)))
    updated = copy.deepcopy(registry)
    for row in updated["workflows"]:
        if row["path"] in selected:
            row["reviewedBlob"] = hashes[row["path"]]
    errors = verify(root, updated)
    if errors:
        raise ValueError("; ".join(errors))
    return updated


def git(*args):
    return subprocess.check_output(["git", "-C", str(ROOT), *args])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", help="Reviewed, staged workflow paths")
    args = parser.parse_args()
    try:
        staged = set(git("diff", "--cached", "--name-only", "--no-renames",
                         "-z", "--", ".github/workflows").decode().split("\0")) - {""}
        if staged != set(args.paths):
            raise ValueError("Stage exactly the explicitly reviewed workflow changes first")
        for path in args.paths:
            if git("show", ":" + path) != (ROOT / path).read_bytes():
                raise ValueError("Unstaged workflow changes: " + path)
        file = ROOT / REGISTRY
        if file.read_bytes() != git("show", "HEAD:" + REGISTRY):
            raise ValueError("Registry already edited: review manually")
        registry = json.loads(file.read_text(encoding="utf-8"))
        updated = synchronize(ROOT, registry, args.paths)
        file.write_text(json.dumps(updated, indent=2, ensure_ascii=False) + "\n",
                        encoding="utf-8")
    except (ValueError, OSError, KeyError, subprocess.CalledProcessError) as exc:
        parser.exit(1, "Inventory synchronization refused: " + str(exc) + "\n")
    print("Reviewed blobs updated. Stage the registry and commit with the workflows.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

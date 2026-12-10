#!/usr/bin/env python3
"""Live advisory consumer; does not alter the canonical manifest or gates."""
import json
import os
from pathlib import Path
import tempfile
import time
from urllib.parse import urlencode
from verify_rm_qa_01b import api
from rm_ci_single_pg_contract import REPO, BRANCH, PATH, require, legacy_refs, producer, project

BASE = "https://api.github.com/repos/" + REPO
OUTPUT = Path("rm-single-pg-live-projection.json")

def read_json(path, token):
    return json.loads(api(BASE + path, token))

def head_fence(get, sha):
    require(get("/branches/" + BRANCH)["commit"]["sha"] == sha, "Stale branch SHA")

def select_run(payload, sha):
    runs = payload["workflow_runs"]
    require(payload["total_count"] == len(runs), "Incomplete shadow run list")
    matches = [r for r in runs if r.get("head_sha") == sha and r.get("head_branch") == BRANCH
               and r.get("event") == "push" and r.get("path", "").split("@")[0] == PATH]
    require(len(matches) <= 1, "Ambiguous shadow run")
    return matches[0] if matches else None

def ready_run(get, sha, sleep=time.sleep):
    query = urlencode({"head_sha": sha, "branch": BRANCH, "event": "push", "per_page": 100})
    endpoint = "/actions/workflows/rm-unified-pg-shadow.yml/runs?" + query
    selected = select_run(get(endpoint), sha)
    if selected is None:
        return None
    run_id = selected["id"]
    require(type(run_id) is int and run_id > 0, "Invalid run id")
    for i in range(17):
        head_fence(get, sha)
        run = get("/actions/runs/" + str(run_id))
        require(run["id"] == run_id and run["head_sha"] == sha, "Shadow identity drift")
        if run["status"] == "completed":
            require(run["conclusion"] == "success", "Shadow producer failed")
            return run
        if i < 16:
            sleep(30)
    raise ValueError("Shadow producer not complete at advisory deadline")

def reconcile(get, download, manifest, sha, sleep=time.sleep):
    head_fence(get, sha)
    refs = legacy_refs(manifest, sha)
    run = ready_run(get, sha, sleep)
    if run is None:
        return {"schema": "RM-CI-SINGLE-PG-LIVE/v1", "sha": sha, "status": "NO_SHADOW_RUN",
                "admission": "NOT_ADMITTED", "reuse": "FORBIDDEN", "fallback": "EXECUTE_REQUIRED"}
    endpoint = "/actions/runs/" + str(run["id"])
    jobs = get(endpoint + "/attempts/" + str(run["run_attempt"]) + "/jobs?per_page=100")
    artifacts = get(endpoint + "/artifacts?per_page=100")
    p = producer(run, jobs, artifacts, sha)
    d = refs["kms-postgres-surefire"]
    q = refs["qr07-full-pg-" + sha]
    with tempfile.TemporaryDirectory(prefix="rm-single-pg-live-") as td:
        root = Path(td)
        files = []
        for label, item in (("domain", d), ("qr", q), ("shadow", p)):
            path = root / (label + ".zip")
            path.write_bytes(download("/actions/artifacts/" + str(item["artifactId"]) + "/zip"))
            files.append(path)
        result = project(sha, manifest, *files, run, jobs, artifacts)
        # Fresh live producer and canonical legacy run identity fence after reading the bytes.
        latest = get(endpoint)
        require(latest["run_attempt"] == run["run_attempt"] and latest["id"] == run["id"]
                and latest["head_sha"] == sha and latest["status"] == "completed"
                and latest["conclusion"] == "success", "Shadow run changed during projection")
        for gate in manifest["required"]:
            actual = get("/actions/runs/" + str(gate["id"]))
            require(actual["id"] == gate["id"] and actual["head_sha"] == sha
                    and actual["head_branch"] == BRANCH and actual["event"] == "push"
                    and actual["name"] == gate["name"] and actual["run_attempt"] == gate["run_attempt"]
                    and actual["status"] == "completed" and actual["conclusion"] == "success",
                    "Legacy run changed during projection: " + gate["name"])
        head_fence(get, sha)
        result["liveStatus"] = "PASS"
        return result

def main():
    sha = os.environ["GITHUB_SHA"]
    require(os.environ["GITHUB_REPOSITORY"] == REPO, "Repository mismatch")
    token = os.environ["GH_TOKEN"]
    manifest = json.loads(Path("rm-exact-sha-manifest.json").read_text())
    result = reconcile(lambda p: read_json(p, token), lambda p: api(BASE + p, token), manifest, sha)
    OUTPUT.write_text(json.dumps(result, indent=2) + "\n")
    print("Single PG live advisory:", result.get("liveStatus", result.get("status")),
          "admission=NOT_ADMITTED; legacy execution policy unchanged")

if __name__ == "__main__":
    main()

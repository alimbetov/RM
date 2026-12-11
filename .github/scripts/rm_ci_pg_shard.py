#!/usr/bin/env python3
"""R1.4 advisory three-shard execution and raw evidence aggregation."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
from collections import Counter
from datetime import datetime
import xml.etree.ElementTree as ET

from rm_ci_single_pg_contract import REPO, BRANCH, DOMAIN, digest, inspect, read_zip, require, qr_payload
from rm_ci_canonical_single_pg import EXPECTED, verify_canonical_archive
from verify_rm_qa_01b import api
from verify_rm_development_admission import evaluate
from verify_ret04_global_artifact import verify_full_archive
import zipfile

PLAN = Path(".github/qualification/rm-pg-shard-plan.json")
SHARDS = {"pg-1", "pg-2", "pg-3"}
SEAL = "rm-pg-shard-seal.json"
ROOT = Path("target")
BASE = "https://api.github.com"
PREFIX = "/repos/" + REPO
ROLE = "rm-pg-shard-role.log"
SHADOW_PATH = ".github/workflows/rm-unified-pg-shadow.yml"
DOMAIN_ROW = {"path": ".github/workflows/kms-r1-qualification.yml", "name": DOMAIN,
              "artifacts": ["kms-h2-surefire", "kms-postgres-surefire", "iam-pii-populated-pg-surefire"]}

def plan():
    p = json.loads(PLAN.read_text())
    require(p["schema"] == "RM-CI-PG-SHARD-PLAN/v1" and p["executionPolicy"] == "SHADOW_ONLY"
            and p["admission"] == "NOT_ADMITTED", "Invalid shard plan policy")
    assignments = p["shards"]
    require(set(assignments) == set(p["expected"]) == SHARDS, "Wrong shard set")
    names = [n for v in assignments.values() for n in v]
    require(len(names) == len(set(names)) == EXPECTED["suites"], "Missing/duplicate shard suite")
    require(all(re.fullmatch(r"[A-Za-z0-9_.]+", n) for n in names), "Invalid suite name")
    require(digest(json.dumps(assignments, sort_keys=True, separators=(",", ":")).encode()) == p["assignmentSha256"],
            "Shard plan digest mismatch")
    sources = {f.relative_to("src/test/java").as_posix()[:-5].replace("/", ".")
               for f in Path("src/test/java").rglob("*.java")
               if re.search(r"Tests?\.java$", f.name)}
    require(sources == set(names), "Source test inventory drift")
    return p

def local_files(root):
    out = {}
    for base in (root / "surefire-reports", root / "qr07-full-pg"):
        for f in base.rglob("*"):
            require(not f.is_symlink(), "Symlink forbidden")
            if f.is_file():
                out[f.relative_to(root).as_posix()] = f.read_bytes()
    out[ROLE] = (root / ROLE).read_bytes()
    return out

def inspect_shard(p, shard, files, sha):
    suites, cases, counts = inspect(files, "surefire-reports/")
    require(suites == set(p["shards"][shard]), "Wrong shard suite ownership: " + shard)
    require(counts == p["expected"][shard], "Shard identity/outcome drift: " + shard)
    require(files.get("qr07-full-pg/exact-sha.txt", b"").decode().strip() == sha,
            "Shard SHA mismatch")
    require(bool(files.get("qr07-full-pg/console.log")) and
            files.get(ROLE, b"").splitlines()[-1:] == [b"RM_SHARD_SQL_ROLE_GATE_PASS"],
            "Missing raw console or successful database-role evidence")
    native = {n for n in files if n.startswith("qr07-full-pg/native-openapi/")}
    require((shard == "pg-3") == bool(native), "Unexpected native export ownership")
    return suites, cases, counts

def seal(p, shard, sha, run, attempt):
    f = local_files(ROOT)
    _, _, counts = inspect_shard(p, shard, f, sha)
    doc = {"schema": "RM-CI-PG-SHARD-SEAL/v1", "repository": REPO, "sha": sha,
           "runId": run, "attempt": attempt, "shard": shard, "planSha256": p["assignmentSha256"],
           "testCounts": counts, "files": {n: digest(b) for n,b in f.items()},
           "admission": "NOT_ADMITTED"}
    (ROOT / SEAL).write_text(json.dumps(doc, indent=2) + "\n")

def verify_seal(p, shard, files, sha, run, attempt):
    require(SEAL in files, "Missing shard seal")
    s = json.loads(files[SEAL])
    raw = {n:b for n,b in files.items() if n != SEAL}
    suites, cases, counts = inspect_shard(p, shard, raw, sha)
    require(s == {"schema": "RM-CI-PG-SHARD-SEAL/v1", "repository": REPO, "sha": sha,
                  "runId": run, "attempt": attempt, "shard": shard,
                  "planSha256": p["assignmentSha256"], "testCounts": counts,
                  "files": {n:digest(b) for n,b in raw.items()}, "admission":"NOT_ADMITTED"},
            "Shard seal mismatch: " + shard)
    return suites, cases, counts

def union(p, archives, sha, run, attempt):
    require(set(archives) == SHARDS, "Missing or foreign shard")
    merged, suites, cases = {}, set(), Counter()
    counts = {}
    for shard, files in sorted(archives.items()):
        ss, sc, sn = verify_seal(p, shard, files, sha, run, attempt)
        require(not suites.intersection(ss), "Duplicate suite across shards")
        suites.update(ss)
        cases.update(sc)
        counts[shard] = sn
        for n,b in files.items():
            if n.startswith(("surefire-reports/", "qr07-full-pg/native-openapi/")):
                require(n not in merged, "Duplicate raw file across shards")
                merged[n] = b
    ms, mc, mn = inspect(merged, "surefire-reports/")
    require(ms == suites and mc == cases and mn == EXPECTED, "Merged identity/outcome drift")
    return merged, counts, mn

def get(path, token):
    return json.loads(api(BASE + path, token))

def elapsed(job):
    t = lambda x: datetime.fromisoformat(x.replace("Z", "+00:00"))
    return (t(job["completed_at"]) - t(job["started_at"])).total_seconds()

def shadow_snapshot(sha, run_id, attempt, token):
    # First attempts only in R1.4A. Never combine carried or partial rerun jobs.
    require(attempt == "1", "Fresh full shadow run required")
    run = get(PREFIX + "/actions/runs/" + run_id, token)
    rid = run["repository"]["id"]
    require(run["id"] == int(run_id) and run["run_attempt"] == 1
            and run["repository"]["full_name"] == run["head_repository"]["full_name"] == REPO
            and run["head_repository"]["id"] == rid and run["head_sha"] == sha
            and run["head_branch"] == BRANCH and run["event"] in ("push", "workflow_dispatch")
            and run["path"].split("@")[0] == SHADOW_PATH, "Invalid shadow run provenance")
    jobs = get(PREFIX + "/actions/runs/" + run_id + "/attempts/1/jobs?per_page=100", token)
    arts = get(PREFIX + "/actions/runs/" + run_id + "/artifacts?per_page=100", token)
    require(jobs["total_count"] == len(jobs["jobs"]) and arts["total_count"] == len(arts["artifacts"]),
            "Incomplete shadow API listing")
    refs, seen_jobs, seen_artifacts = {}, set(), set()
    for shard in sorted(SHARDS):
        js = [j for j in jobs["jobs"] if j["name"] == "pg-shard-" + shard]
        require(len(js) == 1, "Missing/ambiguous shard job")
        j = js[0]
        require(j["run_id"] == int(run_id) and j["run_attempt"] == 1 and j["head_sha"] == sha
                and j["status"] == "completed" and j["conclusion"] == "success" and j["id"] not in seen_jobs,
                "Invalid shard job identity")
        for step in ("Execute isolated PostgreSQL shard", "Publish sealed shard evidence"):
            matches = [s for s in j["steps"] if s["name"] == step]
            require(len(matches) == 1 and matches[0]["conclusion"] == "success", "Missing successful shard step")
        name = "rm-pg-shard-" + sha + "-" + shard + "-attempt-" + attempt
        aa = [a for a in arts["artifacts"] if a["name"] == name]
        require(len(aa) == 1, "Missing/ambiguous shard artifact")
        a = aa[0]; w = a["workflow_run"]
        require(not a["expired"] and a["size_in_bytes"] > 0 and a["id"] not in seen_artifacts
                and w["id"] == int(run_id) and w["head_sha"] == sha and w["head_branch"] == BRANCH
                and w["repository_id"] == w["head_repository_id"] == rid
                and re.fullmatch(r"sha256:[0-9a-f]{64}", a["digest"]), "Invalid shard artifact provenance")
        seen_jobs.add(j["id"]); seen_artifacts.add(a["id"])
        refs[shard] = {"artifactId": a["id"], "sha256": a["digest"][7:],
                       "jobId": j["id"], "seconds": elapsed(j),
                       "startedAt": j["started_at"], "completedAt": j["completed_at"]}
    return refs

def aggregate(p, sha, run_id, attempt, token):
    def fence():
        require(get(PREFIX + "/branches/" + BRANCH, token)["commit"]["sha"] == sha, "Stale branch SHA")
    fence()
    refs = shadow_snapshot(sha, run_id, attempt, token)
    with tempfile.TemporaryDirectory(prefix="rm-shard-aggregate-") as td:
        root = Path(td)
        def download(aid, sha256):
            path = root / (str(aid) + ".zip")
            path.write_bytes(api(BASE + PREFIX + "/actions/artifacts/" + str(aid) + "/zip", token))
            return path, read_zip(path, sha256)
        archives = {k: download(v["artifactId"], v["sha256"])[1] for k,v in refs.items()}
        merged, counts, total = union(p, archives, sha, run_id, attempt)
        # A canonical producer still runs independently. Wait only for its
        # exact-SHA completion, never accept historical parity as current proof.
        for i in range(100):
            try:
                baseline = evaluate(lambda path: get(path, token), [DOMAIN_ROW], sha, REPO)[0]
                break
            except ValueError as e:
                if str(e) not in ("RUN_MISSING", "RUN_PENDING", "JOB_PENDING") or i == 99:
                    raise
                time.sleep(30)
        a = next(a for a in baseline["artifactEvidence"] if a["name"] ==
                 ("kms-postgres-surefire" if baseline["attempt"] == 1 else
                  "kms-postgres-surefire-attempt-" + str(baseline["attempt"])))
        cp, canonical = download(a["id"], a["digest"][7:])
        require(a["id"] not in {v["artifactId"] for v in refs.values()}, "Producer alias collision")
        run = get(PREFIX + "/actions/runs/" + str(baseline["runId"]), token)
        jobs = get(PREFIX + "/actions/runs/" + str(baseline["runId"]) +
                   "/attempts/" + str(baseline["attempt"]) + "/jobs?per_page=100", token)
        require(jobs["total_count"] == len(jobs["jobs"]), "Incomplete canonical jobs")
        gate = {"name": DOMAIN, "sha": sha, "qualificationState": "READY",
                "status": run["status"], "conclusion": run["conclusion"], "id": run["id"],
                "run_attempt": run["run_attempt"], "jobs": [
                    {"name": j["name"], "id": j["id"], "runAttempt": j["run_attempt"],
                     "status": j["status"], "conclusion": j["conclusion"],
                     "skippedSteps": [s["name"] for s in j["steps"] if s["conclusion"] == "skipped"
                                      and not s["name"].startswith(("Post", "Complete job"))]}
                    for j in jobs["jobs"]]}
        proof = verify_canonical_archive(cp.read_bytes(), sha, gate,
                                         {"name": "kms-postgres-surefire", "publishedName": a["name"],
                                          "id": a["id"], "digest": a["digest"]})
        cs, cc, cn = inspect(canonical, "surefire-reports/")
        ss, sc, sn = inspect(merged, "surefire-reports/")
        require(cs == ss and cc == sc and cn == sn == total, "Fresh canonical parity mismatch")
        require(not ROOT.exists(), "Unexpected aggregate target")
        for n,b in merged.items():
            path = ROOT / n
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b)
        qr = ROOT / "qr07-full-pg"
        (qr / "exact-sha.txt").write_text(sha + "\n")
        (qr / "console.log").write_bytes(b"\n".join(archives[k]["qr07-full-pg/console.log"] for k in sorted(SHARDS)))
        subprocess.run(["bash", ".github/scripts/rm-pg-shard-postchecks.sh"], check=True)
        merged["qr07-full-pg/exact-sha.txt"] = (qr / "exact-sha.txt").read_bytes()
        merged["qr07-full-pg/console.log"] = (qr / "console.log").read_bytes()
        merged["qr07-full-pg/returns-r19-native.json"] = (qr / "returns-r19-native.json").read_bytes()
        require(qr_payload(merged, sha) == qr_payload(canonical, sha), "Native JSON parity mismatch")
        with zipfile.ZipFile(root / "merged.zip", "w") as z:
            for n,b in merged.items():
                z.writestr(n,b)
        with zipfile.ZipFile(root / "merged.zip") as z:
            ret04 = verify_full_archive(z, sha)
        require(shadow_snapshot(sha, run_id, attempt, token) == refs, "Shadow evidence changed")
        require(evaluate(lambda path: get(path, token), [DOMAIN_ROW], sha, REPO)[0] == baseline,
                "Canonical evidence changed")
        fence()
        job = next(j for j in jobs["jobs"] if j["name"] == "postgres-integration")
        result = {"schema": "RM-CI-PG-THREE-SHARD-SHADOW/v1", "sha": sha,
                  "runId": run_id, "attempt": attempt, "parity": "PASS",
                  "admission": "NOT_ADMITTED", "executionPolicy": "UNCHANGED",
                  "canonical": proof, "shards": refs, "shardCounts": counts, "union": total,
                  "ret04": ret04, "nativeJsonParity": "PASS", "canonicalJobSeconds": elapsed(job),
                  "maxShardJobSeconds": max(v["seconds"] for v in refs.values()),
                  "sumShardJobSeconds": sum(v["seconds"] for v in refs.values()),
                  "limitations": ["Advisory only; canonical execution remains required.",
                                  "Per-job timings exclude queue and final parity wait."]}
        Path("rm-pg-three-shard-shadow.json").write_text(json.dumps(result, indent=2) + "\n")
        print("THREE_SHARD_FRESH_PARITY_PASS_NOT_ADMITTED")

def main():
    p = plan()
    cmd = sys.argv[1]
    if cmd == "select":
        print(",".join(p["shards"][sys.argv[2]]))
        return
    sha, run, attempt = (os.environ[k] for k in ("GITHUB_SHA","GITHUB_RUN_ID","GITHUB_RUN_ATTEMPT"))
    require(os.environ["GITHUB_REPOSITORY"] == REPO and
            subprocess.check_output(["git","rev-parse","HEAD"], text=True).strip() == sha,
            "Wrong repository or checkout")
    if cmd == "seal":
        seal(p, sys.argv[2], sha, run, attempt)
    elif cmd == "aggregate":
        aggregate(p, sha, run, attempt, os.environ["GH_TOKEN"])
    else:
        raise ValueError("Unknown shard command")

if __name__ == "__main__":
    main()

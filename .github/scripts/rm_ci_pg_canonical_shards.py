#!/usr/bin/env python3
"""Canonical three-shard composition. Re-fetch raw sources at admission, never trust the union alone."""
import json
import os
import re
import subprocess
import tempfile
import time
from datetime import datetime
from pathlib import Path

from rm_ci_single_pg_contract import REPO, BRANCH, digest, positive, read_zip, require
from rm_ci_canonical_single_pg import verify_canonical_archive, EXPECTED

PROTOCOL = "RM-CI-EVIDENCE-CANONICAL-SHARDS-R1/v1"
WORKFLOW = ".github/workflows/kms-r1-qualification.yml"
PREFIX = "/repos/" + REPO
SHARDS = ("pg-1", "pg-2", "pg-3")
SOURCE = "qr07-full-pg/rm-pg-canonical-shard-sources.json"
ROLE = "rm-pg-shard-role.log"
SEAL = "rm-unified-pg-shadow-manifest.json"
RETURNS = "qr07-full-pg/returns-r19-native.json"

def instant(value):
    return datetime.fromisoformat(value.replace("Z", "+00:00"))

def one(items, reason):
    require(len(items) == 1, reason)
    return items[0]

class SourceJobsPending(ValueError):
    """Only a matching, nonterminal source job is retryable during assembly."""


def snapshot(get, sha, run_id, attempt, completed):
    """Trusted API observation; source jobs must be fresh even during assembly."""
    require(re.fullmatch(r"[0-9a-f]{40}", sha) and positive(run_id) and positive(attempt),
            "Invalid source context")
    path = PREFIX + "/actions/runs/" + str(run_id)
    run = get(path)
    def identity(r):
        repo, head = r["repository"], r["head_repository"]
        require(r["id"] == run_id and r["run_attempt"] == attempt and r["head_sha"] == sha
                and r["head_branch"] == BRANCH and r["event"] == "push"
                and r["path"].split("@")[0] == WORKFLOW
                and repo["full_name"] == head["full_name"] == REPO
                and positive(repo["id"]) and repo["id"] == head["id"], "Invalid source run identity")
        return repo["id"]
    rid = identity(run)
    if completed:
        require(run["status"] == "completed" and run["conclusion"] == "success",
                "Canonical source workflow incomplete")
    observed = run if attempt == 1 else get(path + "/attempts/" + str(attempt))
    require(identity(observed) == rid, "Attempt identity drift")
    start = instant(observed["run_started_at"])
    jobs = get(path + "/attempts/" + str(attempt) + "/jobs?per_page=100")
    arts = get(path + "/artifacts?per_page=100")
    require(jobs["total_count"] == len(jobs["jobs"]) and arts["total_count"] == len(arts["artifacts"]),
            "Incomplete source listing")
    refs, ids, job_ids = {}, set(), set()
    source_jobs, pending = {}, []
    for shard in SHARDS:
        job = one([j for j in jobs["jobs"] if j["name"] == "pg-shard-" + shard],
                  "Missing/ambiguous shard job")
        require(job["head_sha"] == sha and job["run_id"] == run_id and job["run_attempt"] == attempt
                and positive(job["id"]) and job["id"] not in job_ids, "Invalid source job identity: " + shard)
        job_ids.add(job["id"])
        source_jobs[shard] = job
        if (not completed and job["status"] in ("queued", "in_progress", "waiting", "pending", "requested")
                and job["conclusion"] is None):
            pending.append(shard)
        else:
            require(job["status"] == "completed" and job["conclusion"] == "success",
                    "Invalid source job state: " + shard + " status=" + str(job["status"])
                    + " conclusion=" + str(job["conclusion"]))
    if pending:
        raise SourceJobsPending("Source job metadata not terminal: " + ", ".join(pending))
    for shard in SHARDS:
        job = source_jobs[shard]
        execute, publish = [one([s for s in job["steps"] if s["name"] == n and s["conclusion"] == "success"],
                                "Missing source execution/publication step")
                            for n in ("Execute isolated PostgreSQL shard", "Publish sealed shard evidence")]
        require(start <= instant(job["started_at"]) <= instant(execute["started_at"])
                <= instant(execute["completed_at"]) <= instant(publish["started_at"])
                <= instant(publish["completed_at"]) <= instant(job["completed_at"]),
                "Source execution timestamp drift")
        name = f"rm-pg-shard-{sha}-{shard}-attempt-{attempt}"
        art = one([a for a in arts["artifacts"] if a["name"] == name], "Missing/ambiguous source artifact")
        w = art["workflow_run"]
        require(art["expired"] is False and positive(art["id"]) and art["id"] not in ids
                and positive(art["size_in_bytes"]) and re.fullmatch(r"sha256:[0-9a-f]{64}", art["digest"])
                and w["id"] == run_id and w["head_sha"] == sha and w["head_branch"] == BRANCH
                and w["repository_id"] == w["head_repository_id"] == rid,
                "Source artifact provenance mismatch")
        require(instant(publish["started_at"]) <= instant(art["created_at"])
                <= instant(art["updated_at"]) <= instant(job["completed_at"]),
                "Source publication timestamp drift")
        ids.add(art["id"])
        refs[shard] = {"artifactId": art["id"], "sha256": art["digest"][7:],
                       "bytes": art["size_in_bytes"], "jobId": job["id"],
                       "startedAt": job["started_at"], "completedAt": job["completed_at"],
                       "createdAt": art["created_at"], "updatedAt": art["updated_at"]}
    return refs

def assembly_snapshot(get, sha, run_id, attempt, sleep=time.sleep):
    """Bounded API convergence only; no retry for identity, failed job or archive errors."""
    for n in range(7):
        require(get(PREFIX + "/branches/" + BRANCH)["commit"]["sha"] == sha, "Stale branch SHA")
        try:
            return snapshot(get, sha, run_id, attempt, False)
        except SourceJobsPending as exc:
            if n == 6:
                raise
            print(f"Source metadata observation {n + 1}/7: {exc}; waiting 5s", flush=True)
            sleep(5)


def validate_aggregate(get, sha, run_id, attempt, artifact_id, aggregate_job_id):
    path = PREFIX + "/actions/runs/" + str(run_id)
    jobs = get(path + "/attempts/" + str(attempt) + "/jobs?per_page=100")
    arts = get(path + "/artifacts?per_page=100")
    require(jobs["total_count"] == len(jobs["jobs"]) and arts["total_count"] == len(arts["artifacts"]),
            "Incomplete aggregate listing")
    job = one([j for j in jobs["jobs"] if j["name"] == "postgres-integration"],
              "Missing/ambiguous aggregate job")
    require(job["id"] == aggregate_job_id and job["head_sha"] == sha
            and job["run_id"] == run_id and job["run_attempt"] == attempt
            and job["status"] == "completed" and job["conclusion"] == "success", "Aggregate identity mismatch")
    assemble_step, upload = [one([s for s in job["steps"] if s["name"] == n and s["conclusion"] == "success"],
                                 "Missing aggregate execution/publication step")
                             for n in ("Assemble canonical source-bound PostgreSQL evidence",
                                       "Upload PostgreSQL test results")]
    require(instant(job["started_at"]) <= instant(assemble_step["started_at"])
            <= instant(assemble_step["completed_at"]) <= instant(upload["started_at"])
            <= instant(upload["completed_at"]) <= instant(job["completed_at"]), "Aggregate timestamp drift")
    name = "kms-postgres-surefire" if attempt == 1 else "kms-postgres-surefire-attempt-" + str(attempt)
    art = one([a for a in arts["artifacts"] if a["name"] == name], "Missing/ambiguous aggregate artifact")
    require(art["id"] == artifact_id and art["expired"] is False
            and instant(upload["started_at"]) <= instant(art["created_at"])
            <= instant(art["updated_at"]) <= instant(job["completed_at"]), "Aggregate publication provenance mismatch")
    return {"jobId": job["id"], "artifactId": art["id"], "digest": art["digest"]}

def archive_files(raw, expected):
    with tempfile.TemporaryDirectory(prefix="rm-pg-source-") as td:
        path = Path(td) / "raw.zip"
        path.write_bytes(raw)
        return read_zip(path, expected)

def project(plan, refs, fetch_bytes, sha, run_id, attempt):
    from rm_ci_pg_shard import union
    require(set(refs) == set(SHARDS), "Source inventory mismatch")
    archives = {}
    for key, ref in refs.items():
        raw = fetch_bytes(ref["artifactId"])
        require(len(raw) == ref["bytes"], "Source archive size mismatch")
        archives[key] = archive_files(raw, ref["sha256"])
    merged, counts, total = union(plan, archives, sha, str(run_id), str(attempt))
    require(total == EXPECTED, "Canonical union baseline mismatch")
    for key in SHARDS:
        merged["qr07-full-pg/shard-role/" + key + ".log"] = archives[key][ROLE]
        merged["qr07-full-pg/shard-console/" + key + ".log"] = archives[key]["qr07-full-pg/console.log"]
    merged["qr07-full-pg/exact-sha.txt"] = (sha + "\n").encode()
    merged["qr07-full-pg/console.log"] = b"\n".join(archives[k]["qr07-full-pg/console.log"] for k in SHARDS)
    proof = {"schema": PROTOCOL, "sha": sha, "runId": run_id, "attempt": attempt,
             "sources": refs, "shardCounts": counts, "union": total,
             "countedFullExecutions": 1, "reuseAcrossSha": "FORBIDDEN"}
    merged[SOURCE] = (json.dumps(proof, sort_keys=True, indent=2) + "\n").encode()
    return merged, proof

def native_returns(files):
    import verify_returns_r19 as r
    with tempfile.TemporaryDirectory(prefix="rm-pg-native-") as td:
        root = Path(td)
        for n, b in files.items():
            if n.startswith("surefire-reports/") or n.startswith("qr07-full-pg/native-openapi/"):
                path = root / n
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(b)
        reports = root / "surefire-reports"
        cases = r.verify_cases(reports, r.HTTP, r.NATIVE)
        cases += r.verify_cases(reports, r.ERROR, ["commercialConflictsAreStableSafeProblems"])
        routes = r.verify_contract(root / "qr07-full-pg/native-openapi/rm-native-v1.openapi.json")
        return {"scope": "native", "required": len(cases), "passed": cases, "reviewedRoutes": routes}

def compare_projection(files, projected):
    require(set(files) == set(projected) | {RETURNS, SEAL}, "Canonical projection inventory mismatch")
    require(all(files[n] == b for n, b in projected.items()), "Canonical raw byte provenance mismatch")
    require(json.loads(files[RETURNS]) == native_returns(projected), "Derived Returns proof mismatch")

def verify(data, sha, gate, artifact, get, fetch_bytes):
    from rm_ci_pg_shard import plan
    def fence():
        require(get(PREFIX + "/branches/" + BRANCH)["commit"]["sha"] == sha, "Stale branch SHA")
    fence()
    proof = verify_canonical_archive(data, sha, gate, artifact)
    aggregation = validate_aggregate(get, sha, gate["id"], gate["run_attempt"], artifact["id"], proof["producerJobId"])
    require(aggregation["digest"] == artifact["digest"], "Aggregate metadata digest drift")
    refs = snapshot(get, sha, gate["id"], gate["run_attempt"], True)
    require(artifact["id"] not in {r["artifactId"] for r in refs.values()}, "Producer alias collision")
    manifest_jobs = {j["id"] for j in gate["jobs"] if j["conclusion"] == "success"}
    require({r["jobId"] for r in refs.values()} <= manifest_jobs, "Source jobs missing from mandatory gate")
    projected, source = project(plan(), refs, fetch_bytes, sha, gate["id"], gate["run_attempt"])
    files = archive_files(data, artifact["digest"][7:])
    compare_projection(files, projected)
    require(snapshot(get, sha, gate["id"], gate["run_attempt"], True) == refs, "Source evidence changed")
    require(validate_aggregate(get, sha, gate["id"], gate["run_attempt"], artifact["id"],
                               proof["producerJobId"]) == aggregation, "Aggregate evidence changed")
    fence()
    return dict(proof, schema=PROTOCOL, sourceProvenance=source, sourceArtifactCount=3,
                sourceArtifactIds=sorted(r["artifactId"] for r in refs.values()))

def assemble():
    from rm_ci_pg_shard import plan, get, ROOT, BASE
    from verify_rm_qa_01b import api
    from rm_unified_pg_shadow_manifest import seal
    sha, run, attempt = (os.environ[k] for k in ("GITHUB_SHA", "GITHUB_RUN_ID", "GITHUB_RUN_ATTEMPT"))
    token = os.environ["GH_TOKEN"]
    require(os.environ["GITHUB_REPOSITORY"] == REPO and
            subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip() == sha,
            "Wrong repository or checkout")
    def observe(path):
        return get(path, token)
    def fence():
        require(observe(PREFIX + "/branches/" + BRANCH)["commit"]["sha"] == sha, "Stale branch SHA")
    fence()
    refs = assembly_snapshot(observe, sha, int(run), int(attempt))
    projected, _ = project(plan(), refs, lambda aid: api(BASE + PREFIX + "/actions/artifacts/" + str(aid) + "/zip", token),
                           sha, int(run), int(attempt))
    require(not ROOT.exists(), "Unexpected aggregate target")
    for n,b in projected.items():
        path = ROOT / n
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(b)
    subprocess.run(["bash", ".github/scripts/rm-pg-shard-postchecks.sh"], check=True)
    require(json.loads((ROOT / RETURNS).read_bytes()) == native_returns(projected), "Derived Returns proof mismatch")
    raw_seal = seal(ROOT, sha, REPO, run, attempt)
    (ROOT / SEAL).write_text(json.dumps(raw_seal, indent=2) + "\n")
    require(snapshot(observe, sha, int(run), int(attempt), False) == refs, "Source evidence changed")
    fence()
    print("CANONICAL_THREE_SHARD_SOURCE_PROVENANCE_PASS")

if __name__ == "__main__":
    assemble()

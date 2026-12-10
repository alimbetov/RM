#!/usr/bin/env python3
"""Development-only execution evidence. No selective execution or release authorization."""
import json
from datetime import datetime
import os
import re
import subprocess
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from verify_rm_ci_workflow_inventory import verify as verify_inventory

ROOT = Path(__file__).resolve().parents[2]
POLICY = {"schema": "RM-CI-R3.6B/v1", "purpose": "DEVELOPMENT_ONLY",
          "executionPolicy": "UNCHANGED", "fallback": "FULL_REQUIRED",
          "reuse": "FORBIDDEN", "releaseAdmission": "DENIED"}

def require(condition, reason):
    if not condition:
        raise ValueError(reason)

def load_contract(root):
    c = json.loads((root / ".github/qualification/rm-development-admission.json").read_text())
    inventory = json.loads((root / ".github/qualification/rm-ci-workflow-dependencies.json").read_text())
    require(not verify_inventory(root, inventory), "INVENTORY_INVALID")
    require(set(c) == set(POLICY) | {"required"} and all(c[k] == v for k, v in POLICY.items()), "POLICY_INVALID")
    expected = {(r["path"], r["workflowName"]) for r in inventory["workflows"] if r["mandatoryRelease"]}
    required = c["required"]
    require(len(required) == 12 and {(r["path"], r["name"]) for r in required} == expected, "GATE_SET_INVALID")
    exact = (root / ".github/workflows/rm-exact-sha-admission.yml").read_text()
    artifacts = {name: [x.strip().replace("'", "").replace("+sha", "{sha}") for x in values.split(",")]
                 for name, values in re.findall(r"\{name:'([^']+)',artifacts:\[([^\]]+)\]\}", exact)}
    for row in required:
        require(set(row) == {"path", "name", "artifacts"} and row["artifacts"] == artifacts.get(row["name"]) and bool(row["artifacts"]), "ARTIFACT_CONTRACT_INVALID")
    return required

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

def api(path, token):
    req = urllib.request.Request("https://api.github.com" + path,
                                 headers={"Authorization": "Bearer " + token,
                                          "Accept": "application/vnd.github+json",
                                          "X-GitHub-Api-Version": "2022-11-28"})
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=30) as response:
        return json.load(response)

def pages(get, path, key):
    result = []
    for page in range(1, 101):
        data = get(path + ("&" if "?" in path else "?") + "per_page=100&page=" + str(page))
        rows = data[key]
        require(isinstance(rows, list), "INVALID_API_PAGE")
        result.extend(rows)
        if len(rows) < 100:
            return result
    raise ValueError("PAGINATION_LIMIT")

def instant(value):
    parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    require(parsed.tzinfo is not None, "INVALID_TIMESTAMP")
    return parsed


def observation_identity(run):
    return tuple(run[k] for k in
                 ("id", "run_attempt", "head_sha", "head_branch", "event", "path",
                  "name", "status", "conclusion", "run_started_at")) + tuple(
                      run[k]["id"] for k in ("repository", "head_repository"))


def check_attempt_identity(run, attempt):
    require(observation_identity(run) == observation_identity(attempt), "ATTEMPT_IDENTITY")
    # Run and attempt endpoints have independent mutable update timestamps.
    # Each must have a valid interval; neither can extend the other's bound.
    for view in (run, attempt):
        require(instant(view["run_started_at"]) <= instant(view["updated_at"]),
                "ATTEMPT_TIME_SCOPE")


def attempt_artifact_name(template, sha, attempt):
    if "{attempt}" in template:
        return template.format(sha=sha, attempt=attempt)
    name = template.format(sha=sha)
    return name if attempt == 1 else f"{name}-attempt-{attempt}"


def job_names(jobs):
    require(all(type(j.get("id")) is int and j["id"] > 0
                and isinstance(j.get("name"), str) and bool(j["name"]) for j in jobs),
            "JOB_IDENTITY")
    names = {j["name"] for j in jobs}
    require(len(names) == len(jobs) == len({j["id"] for j in jobs}), "JOB_IDENTITY")
    return names


def check_gate(row, run, jobs, artifacts, sha, first_jobs=None):
    require(run["head_sha"] == sha and run["head_branch"] == "base_dev" and run["event"] == "push"
            and run["path"] == row["path"] and run["name"] == row["name"], "RUN_IDENTITY")
    require(run["status"] == "completed" and run["conclusion"] == "success"
            and type(run["run_attempt"]) is int and run["run_attempt"] > 0, "RUN_NOT_SUCCESS")
    # Reruns require fresh, attempt-named artifacts and every original job.
    require(run["repository"]["id"] == run["head_repository"]["id"], "FOREIGN_HEAD_REPOSITORY")
    # Identity violations remain terminal even when a job is not settled.
    # An empty list or incomplete status can be a lagging API view; never
    # admit it. The bounded outer poll must obtain complete fresh evidence.
    require(all(j["head_sha"] == sha and j["run_id"] == run["id"]
                and j["run_attempt"] == run["run_attempt"] for j in jobs), "JOB_IDENTITY")
    require(bool(jobs), "JOB_PENDING")
    require(all(j["conclusion"] in (None, "success") for j in jobs), "JOB_NOT_SUCCESS")
    require(all(j["status"] == "completed" and j["conclusion"] is not None
                for j in jobs), "JOB_PENDING")
    names = job_names(jobs)
    if run["run_attempt"] > 1:
        require(bool(first_jobs), "RERUN_PROVENANCE_UNAVAILABLE")
        require(all(j["head_sha"] == sha and j["run_id"] == run["id"]
                    and j["run_attempt"] == 1 and j["status"] == "completed"
                    for j in first_jobs), "RERUN_BASELINE_IDENTITY")
        require(job_names(first_jobs) == names
                and not ({j["id"] for j in first_jobs} & {j["id"] for j in jobs}),
                "PARTIAL_RERUN_NOT_ADMITTED")
        # GitHub may synthesize new job IDs and attempt numbers for carried
        # jobs. Their original execution interval is still before this attempt.
        # A new ID alone is not fresh execution evidence.
        for job in jobs:
            started = job.get("started_at")
            completed = job.get("completed_at")
            require(isinstance(started, str) and isinstance(completed, str),
                    "RERUN_JOB_TIME_UNAVAILABLE")
            require(instant(started) <= instant(completed)
                    <= instant(run["updated_at"]), "RERUN_JOB_TIME_SCOPE")
            require(instant(started) >= instant(run["run_started_at"]),
                    "PARTIAL_RERUN_NOT_ADMITTED")
    ids = set()
    artifact_evidence = []
    for template in row["artifacts"]:
        expected = attempt_artifact_name(template, sha, run["run_attempt"])
        matches = [a for a in artifacts if a["name"] == expected]
        require(len(matches) == 1, "ARTIFACT_MISSING_OR_AMBIGUOUS: " + expected)
        a = matches[0]
        require(a["expired"] is False and type(a["id"]) is int and a["id"] > 0
                and a["size_in_bytes"] > 0 and a["id"] not in ids, "ARTIFACT_INVALID")
        provenance = a["workflow_run"]
        require(provenance["id"] == run["id"] and provenance["head_sha"] == sha
                and provenance["head_branch"] == "base_dev"
                and provenance["repository_id"] == run["repository"]["id"]
                and provenance["head_repository_id"] == run["head_repository"]["id"], "ARTIFACT_PROVENANCE")
        require(re.fullmatch(r"sha256:[0-9a-f]{64}", a["digest"]), "ARTIFACT_DIGEST_MISSING")
        require(instant(run["run_started_at"]) <= instant(a["created_at"])
                <= instant(a["updated_at"]) <= instant(run["updated_at"]), "ARTIFACT_TIME_SCOPE")
        ids.add(a["id"])
        artifact_evidence.append({"id": a["id"], "name": a["name"], "digest": a["digest"],
                                  "bytes": a["size_in_bytes"], "createdAt": a["created_at"],
                                  "updatedAt": a["updated_at"]})
    return {"path": row["path"], "runId": run["id"], "attempt": run["run_attempt"],
            "jobIds": sorted(j["id"] for j in jobs), "artifactIds": sorted(ids),
            "artifactEvidence": sorted(artifact_evidence, key=lambda a: a["name"])}

def evaluate(get, required, sha, repo):
    require(re.fullmatch(r"[0-9a-f]{40}", sha) and re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo), "INVALID_CONTEXT")
    prefix = "/repos/" + repo
    branch = prefix + "/branches/base_dev"
    require(get(branch)["commit"]["sha"] == sha, "STALE_SHA")
    evidence = []
    observed = []
    require(bool(required) and len({r["path"] for r in required}) == len(required), "INVALID_REQUIRED_SET")
    for row in required:
        workflow = urllib.parse.quote(row["path"].rsplit("/", 1)[1], safe="")
        runs = pages(get, prefix + "/actions/workflows/" + workflow + "/runs?branch=base_dev&event=push&head_sha=" + sha, "workflow_runs")
        require(bool(runs), "RUN_MISSING")
        run = max(runs, key=lambda r: r["id"])
        run_path = prefix + "/actions/runs/" + str(run["id"])
        try:
            require(run["status"] == "completed", "RUN_PENDING")
            require(run["conclusion"] == "success", "RUN_NOT_SUCCESS")
            require(type(run["run_attempt"]) is int and run["run_attempt"] > 0, "RUN_IDENTITY")
            attempt_path = run_path + "/attempts/" + str(run["run_attempt"])
            attempt_run = run
            first_jobs = None
            if run["run_attempt"] > 1:
                attempt_run = get(attempt_path)
                check_attempt_identity(run, attempt_run)
                first_jobs = pages(get, run_path + "/attempts/1/jobs", "jobs")
            jobs = pages(get, attempt_path + "/jobs", "jobs")
            artifacts = pages(get, run_path + "/artifacts", "artifacts")
            proof = check_gate(row, attempt_run, jobs, artifacts, sha, first_jobs)
            if run["run_attempt"] > 1:
                require(check_gate(row, run, jobs, artifacts, sha, first_jobs) == proof,
                        "ATTEMPT_EVIDENCE_MISMATCH")
            evidence.append(proof)
        except ValueError as exc:
            exc.workflow_name = row["name"]
            exc.workflow_run_id = run["id"]
            raise
        observed.append((row, run, attempt_run, run_path, workflow, first_jobs))
    # Revisit ALL gates after collection, not only immediately after each gate.
    # This detects observed changes but is not an atomic GitHub snapshot.
    for row, run, attempt_run, run_path, workflow, first_jobs in observed:
        latest = pages(get, prefix + "/actions/workflows/" + workflow + "/runs?branch=base_dev&event=push&head_sha=" + sha, "workflow_runs")
        require(bool(latest), "RUN_CHANGED")
        latest_run = max(latest, key=lambda r: r["id"])
        require(observation_identity(latest_run) == observation_identity(run)
                and latest_run["updated_at"] == run["updated_at"], "RUN_CHANGED")
        fresh = get(run_path)
        require(observation_identity(fresh) == observation_identity(run)
                and fresh["updated_at"] == run["updated_at"], "RUN_CHANGED")
        fresh_attempt = fresh
        if run["run_attempt"] > 1:
            fresh_attempt = get(run_path + "/attempts/" + str(run["run_attempt"]))
            check_attempt_identity(fresh, fresh_attempt)
            require(fresh_attempt["updated_at"] == attempt_run["updated_at"], "ATTEMPT_CHANGED")
        jobs = pages(get, run_path + "/attempts/" + str(run["run_attempt"]) + "/jobs", "jobs")
        artifacts = pages(get, run_path + "/artifacts", "artifacts")
        prior = next(e for e in evidence if e["path"] == row["path"])
        current = check_gate(row, fresh, jobs, artifacts, sha, first_jobs)
        if run["run_attempt"] > 1:
            require(check_gate(row, fresh_attempt, jobs, artifacts, sha, first_jobs) == current,
                    "ATTEMPT_EVIDENCE_MISMATCH")
        require(current["artifactEvidence"] == prior["artifactEvidence"], "ARTIFACT_CHANGED")
        require(current["jobIds"] == prior["jobIds"], "JOB_CHANGED")
    require(get(branch)["commit"]["sha"] == sha, "STALE_SHA")
    physical_ids = [aid for item in evidence for aid in item["artifactIds"]]
    require(len(physical_ids) == len(set(physical_ids)), "DUPLICATE_PHYSICAL_ARTIFACT_ID")
    return evidence

def retryable(exc):
    # Only observation failures, never terminal provenance/qualification
    # failures. The workflow already has a finite 160-poll deadline.
    return ((isinstance(exc, ValueError) and str(exc) in
             {"RUN_MISSING", "RUN_PENDING", "JOB_PENDING"})
            or (isinstance(exc, urllib.error.HTTPError) and exc.code in
                {500, 502, 503, 504}))


def main():
    result = dict(POLICY, developmentAdmission="FAIL", evidenceScope="EXECUTION_METADATA_ONLY",
                  selectiveExecution="DENIED", evidenceProtocol="RM-CI-EVIDENCE-CANONICAL-SHARDS-R1/v1", evidence=[])
    try:
        sha = os.environ["GITHUB_SHA"]
        repo = os.environ["GITHUB_REPOSITORY"]
        token = os.environ["GH_TOKEN"]
        require(bool(token), "TOKEN_MISSING")
        require(subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip() == sha, "CHECKOUT_MISMATCH")
        require(not subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=ROOT, text=True).strip(), "DIRTY_CHECKOUT")
        result.update(sha=sha, repository=repo)
        result["evidence"] = evaluate(lambda p: api(p, token), load_contract(ROOT), sha, repo)
        # Reconcile the three raw source identities independently of the
        # canonical aggregate. Source archives are lineage, not extra tests.
        from rm_ci_pg_canonical_shards import snapshot, validate_aggregate, WORKFLOW
        domain = next(e for e in result["evidence"] if e["path"] == WORKFLOW)
        sources = snapshot(lambda p: api(p, token), sha, domain["runId"], domain["attempt"], True)
        ids = {r["artifactId"] for r in sources.values()}
        require(len(ids) == 3 and not ids.intersection(
            aid for e in result["evidence"] for aid in e["artifactIds"]), "SHARD_SOURCE_ALIAS")
        require({r["jobId"] for r in sources.values()} <= set(domain["jobIds"]), "SHARD_JOB_LINEAGE")
        require(snapshot(lambda p: api(p, token), sha, domain["runId"], domain["attempt"], True) == sources,
                "SHARD_SOURCE_CHANGED")
        require(api("/repos/" + repo + "/branches/base_dev", token)["commit"]["sha"] == sha, "STALE_SHA")
        jobs = api("/repos/" + repo + "/actions/runs/" + str(domain["runId"]) +
                   "/attempts/" + str(domain["attempt"]) + "/jobs?per_page=100", token)
        aggregate_jobs = [j for j in jobs["jobs"] if j["name"] == "postgres-integration"]
        require(len(aggregate_jobs) == 1 and aggregate_jobs[0]["id"] in domain["jobIds"], "SHARD_AGGREGATE_JOB")
        name = attempt_artifact_name("kms-postgres-surefire", sha, domain["attempt"])
        artifact = next(a for a in domain["artifactEvidence"] if a["name"] == name)
        aggregate = validate_aggregate(lambda p: api(p, token), sha, domain["runId"], domain["attempt"],
                                       artifact["id"], aggregate_jobs[0]["id"])
        require(aggregate["digest"] == artifact["digest"], "SHARD_AGGREGATE_DIGEST")
        require(api("/repos/" + repo + "/branches/base_dev", token)["commit"]["sha"] == sha, "STALE_SHA")
        result["canonicalShardSources"] = sources
        result["canonicalShardAggregate"] = aggregate
        result["developmentAdmission"] = "PASS"
    except Exception as exc:
        result["reason"] = type(exc).__name__ + ": " + str(exc)
        result["retryable"] = retryable(exc)
        if hasattr(exc, "workflow_name"):
            result["failedWorkflow"] = exc.workflow_name
            result["failedRunId"] = exc.workflow_run_id
            if str(exc) == "PARTIAL_RERUN_NOT_ADMITTED":
                result["recovery"] = "FULL_WORKFLOW_RERUN_REQUIRED"
                result["recoveryCommand"] = f"gh run rerun {exc.workflow_run_id} --repo {repo}"
    print(json.dumps(result, indent=2))
    return int(result["developmentAdmission"] != "PASS")

if __name__ == "__main__":
    raise SystemExit(main())

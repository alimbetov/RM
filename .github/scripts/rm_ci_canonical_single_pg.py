#!/usr/bin/env python3
"""Canonical raw single producer validation; no business/release admission."""
import json
from pathlib import Path
import tempfile

from rm_ci_single_pg_contract import (
    DOMAIN, SEAL, REPO, digest, inspect, positive, read_zip, require, qr_payload,
)

PROTOCOL = "RM-CI-EVIDENCE-SINGLE-PG-R1/v1"
ARTIFACT = "kms-postgres-surefire"
# Reviewed feature-freeze baseline; inventory changes need explicit review.
EXPECTED = {"suites": 182, "executions": 1731, "passed": 1691, "skipped": 40,
            "identityOutcomeSha256": "ee2f14b41771c0dd1cba3e033d35689532cc184f27fd556b0f68151c6daa9c7d"}

def verify_canonical_archive(data, sha, gate, artifact):
    require(gate.get("name") == DOMAIN and gate.get("sha") == sha
            and gate.get("qualificationState") == "READY"
            and gate.get("status") == "completed" and gate.get("conclusion") == "success"
            and positive(gate.get("id")) and positive(gate.get("run_attempt")),
            "Invalid canonical producer gate")
    attempt = gate["run_attempt"]
    expected_name = ARTIFACT if attempt == 1 else ARTIFACT + "-attempt-" + str(attempt)
    require(artifact.get("name") == ARTIFACT and artifact.get("publishedName") == expected_name
            and positive(artifact.get("id")) and artifact.get("digest") == "sha256:" + digest(data),
            "Invalid canonical producer artifact identity")
    jobs = [j for j in gate.get("jobs", []) if j.get("name") == "postgres-integration"]
    require(len(jobs) == 1, "Missing/ambiguous canonical producer job")
    job = jobs[0]
    require(positive(job.get("id")) and job.get("runAttempt") == attempt
            and job.get("status") == "completed" and job.get("conclusion") == "success"
            and job.get("skippedSteps") == [], "Canonical producer job not fully executed")
    with tempfile.TemporaryDirectory(prefix="rm-canonical-pg-") as tmp:
        archive = Path(tmp) / "producer.zip"
        archive.write_bytes(data)
        files = read_zip(archive, artifact["digest"][7:])
    suites, cases, counts = inspect(files, "surefire-reports/")
    require(counts == EXPECTED, "Canonical test identity/outcome drift from reviewed baseline")
    qr_payload(files, sha)
    seal = json.loads(files[SEAL])
    require(seal.get("schema") == "RM-CI-UNIFIED-PG-SHADOW/v1"
            and seal.get("repository") == REPO and seal.get("sha") == sha
            and seal.get("runId") == str(gate["id"]) and seal.get("runAttempt") == str(attempt)
            and seal.get("status") == "SHADOW_CANDIDATE_COMPLETE"
            and seal.get("admission") == "NOT_ADMITTED" and seal.get("reuse") == "FORBIDDEN",
            "Canonical raw seal identity/disposition mismatch")
    require(seal.get("testCounts") == counts and seal.get("files") ==
            {n: digest(b) for n, b in files.items() if n != SEAL}, "Canonical raw seal content mismatch")
    return {"schema": PROTOCOL, "sha": sha, "artifactId": artifact["id"],
            "sha256": artifact["digest"][7:], "producerRunId": gate["id"], "producerAttempt": attempt,
            "producerJobId": job["id"], "logicalConsumers": {
                "DOMAIN_FULL_PG": artifact["id"], "QR_FULL_PG": artifact["id"]},
            "countedFullExecutions": 1, "fullPgTestCounts": counts,
            "admission": "TECHNICAL_EVIDENCE_ONLY", "reuseAcrossSha": "FORBIDDEN"}

# RM-CI-EVIDENCE-R1 — Attempt-aware qualification provenance

Development candidate only. Release admission HOLD; selective execution and evidence reuse FORBIDDEN. No business changes or new gate exemptions.

## Incident

At b6743b0ebe0af8946dd682c125ebd106e4d45878, CRM R1.2 run 46169707868 failed on attempt 1 with Maven Central HTTP 429 and succeeded on attempt 2. Exact-SHA passed; independent Development Admission correctly denied unproven rerun provenance. Do not retroactively admit this legacy attempt.

## Protocol R1A

- All 12 mandatory evidence-producing workflows keep logical artifact names on attempt 1. Attempts greater than 1 publish with a mandatory `-attempt-N` suffix derived from GitHub's run attempt context. No fallback to first-attempt names or prior artifacts.
- Keep logical names in the Exact-SHA manifest for existing Surefire/business mappings; record the published name, API digest and artifact ID independently.
- Development Admission requires exact repository, branch, push event, workflow path/name, commit SHA, run and attempt identity. For reruns it queries the explicit attempt endpoint and compares the complete first-attempt job identity set with the current attempt set. Partial multi-job reruns are denied. Every current job must be successful, all required artifacts must be present, and prior job IDs cannot be reused.
- Artifact metadata must match run/repository/SHA/branch and be created within the attempt time window, unique, nonempty, unexpired, with SHA-256 digest. Development evidence records job IDs, artifact IDs and metadata and rechecks latest run, current job IDs, artifact metadata and branch HEAD.
- Exact-SHA selects attempt-bound artifacts, rejects partial reruns, validates provenance metadata and passes published names and digests to the content verifier. The latter hashes downloaded ZIP bytes before parsing test evidence. Existing Surefire, semantic business, migration and production-release constraints remain.
- First-attempt names remain compatible; legacy unscoped artifacts from reruns cannot be used. Full qualification for a new SHA remains required.

## Qualification

Unit negatives: previous attempt archive, stale timestamp, partial original job set, reused job ID, inconsistent attempt endpoint, archive digest mismatch and wrong published name. Preserve branch/run/artifact race tests and business evidence checks.

Live R1B: qualify this exact SHA with all mandatory workflows; perform a controlled full rerun of a mandatory workflow and verify both admission gates with fresh attempt evidence. Negative cases must fail closed. This specification claims no runtime evidence.

The module-postgresql skipped check on push is intentional: rm-manual-module-tests.yml restricts it to workflow_dispatch with PostgreSQL selected. Mandatory PostgreSQL workflows remain required independently.

## R1B.5A — independent endpoint timestamp semantics

Live CRM rerun 46172210499 attempt 2 on 9867cea8 exposed different stable updated_at values (18:01:55Z run, 18:01:56Z attempt). Exact identity, status, conclusion and start time remain mandatory. Mutable updated_at values are not cross-endpoint identifiers. Both time intervals must independently contain artifact timestamps; both observations must remain stable through final fences. No arbitrary tolerance, no reuse, no production admission. Regressions cover positive and negative skew, invalid intervals, evidence beyond either bound, changed final observations and immutable identity mismatch. New exact-SHA baseline and live rerun remain required.

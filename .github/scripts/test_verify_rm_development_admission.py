import copy
import unittest
import urllib.error
from verify_rm_development_admission import ROOT, load_contract, check_gate, evaluate, retryable, attempt_artifact_name

SHA = "a" * 40
ROW = {"path": ".github/workflows/test.yml", "name": "Test", "artifacts": ["test-{sha}"]}
RUN = {"id": 1, "head_sha": SHA, "head_branch": "base_dev", "event": "push",
       "path": ROW["path"], "name": ROW["name"], "status": "completed",
       "conclusion": "success", "run_attempt": 1, "repository": {"id": 7}, "head_repository": {"id": 7},
       "run_started_at": "2026-11-27T01:00:00Z", "updated_at": "2026-11-27T02:00:00Z"}
JOB = {"id": 10, "name": "qualification", "status": "completed", "conclusion": "success",
       "head_sha": SHA, "run_id": 1, "run_attempt": 1}
ART = {"id": 4, "name": "test-" + SHA, "expired": False, "size_in_bytes": 10,
       "digest": "sha256:" + "a"*64, "created_at": "2026-11-27T01:30:00Z",
       "updated_at": "2026-11-27T01:30:00Z",
       "workflow_run": {"id": 1, "head_sha": SHA, "head_branch": "base_dev",
                        "repository_id": 7, "head_repository_id": 7}}

class DevelopmentAdmissionTest(unittest.TestCase):
    def test_explicit_attempt_artifact_names(self):
        self.assertEqual("evt-"+SHA+"-attempt-1", attempt_artifact_name("evt-{sha}-attempt-{attempt}", SHA, 1))
        self.assertEqual("url-"+SHA+"-2", attempt_artifact_name("url-{sha}-{attempt}", SHA, 2))
        self.assertEqual("legacy-"+SHA+"-attempt-2", attempt_artifact_name("legacy-{sha}", SHA, 2))

    def test_repository_contract(self):
        self.assertEqual(12, len(load_contract(ROOT)))

    def test_success(self):
        self.assertEqual([4], check_gate(ROW, RUN, [JOB], [ART], SHA)["artifactIds"])

    def test_wrong_run(self):
        for key, value in [("head_sha", "b"*40), ("head_branch", "main"), ("event", "workflow_dispatch"),
                           ("path", "wrong"), ("name", "wrong"), ("status", "in_progress"),
                           ("conclusion", "failure"), ("run_attempt", 0)]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                check_gate(ROW, dict(RUN, **{key: value}), [JOB], [ART], SHA)

    def test_jobs(self):
        for jobs in ([], [dict(JOB, conclusion="skipped")], [dict(JOB, run_attempt=2)],
                     [dict(JOB, head_sha="b"*40)], [dict(JOB, run_id=2)]):
            with self.assertRaises(ValueError):
                check_gate(ROW, RUN, jobs, [ART], SHA)

    def test_incomplete_job_evidence_retries_but_never_admits(self):
        for jobs in ([], [dict(JOB, status="in_progress", conclusion=None)],
                     [dict(JOB, conclusion=None)]):
            with self.subTest(jobs=jobs), self.assertRaisesRegex(ValueError, "JOB_PENDING") as cm:
                check_gate(ROW, RUN, jobs, [ART], SHA)
            self.assertTrue(retryable(cm.exception))
        for jobs in ([dict(JOB, conclusion="failure")],
                     [dict(JOB, status="queued", conclusion=None, head_sha="b"*40)],
                     [dict(JOB, status="queued", conclusion=None, run_attempt=2)]):
            with self.subTest(jobs=jobs), self.assertRaises(ValueError) as cm:
                check_gate(ROW, RUN, jobs, [ART], SHA)
            self.assertFalse(retryable(cm.exception))

    def test_http_transient_and_terminal_errors(self):
        for status in (500, 502, 503, 504, 401, 403, 404, 422):
            error = urllib.error.HTTPError("https://api.github.com", status, "error", {}, None)
            self.assertEqual(status in (500, 502, 503, 504), retryable(error))
        self.assertFalse(retryable(ValueError("RERUN_PROVENANCE_UNAVAILABLE")))
        self.assertFalse(retryable(ValueError("ARTIFACT_PROVENANCE")))

    def test_job_failure_identifies_workflow_and_run(self):
        original = self.fixture()
        def get(path):
            return {"jobs": []} if "/jobs?" in path else original(path)
        with self.assertRaisesRegex(ValueError, "JOB_PENDING") as cm:
            evaluate(get, [ROW], SHA, "alimbetov/RM")
        self.assertEqual(ROW["name"], cm.exception.workflow_name)
        self.assertEqual(RUN["id"], cm.exception.workflow_run_id)

    def test_artifacts(self):
        for artifacts in ([], [ART, copy.copy(ART)], [dict(ART, expired=True)], [dict(ART, size_in_bytes=0)],
                          [dict(ART, id=0)], [dict(ART, name="other")]):
            with self.assertRaises(ValueError):
                check_gate(ROW, RUN, [JOB], artifacts, SHA)

    def test_stale_branch(self):
        with self.assertRaises(ValueError):
            evaluate(lambda _: {"commit": {"sha": "b"*40}}, [ROW], SHA, "alimbetov/RM")

    def test_missing_run(self):
        def get(path):
            return {"commit": {"sha": SHA}} if "/branches/" in path else {"workflow_runs": []}
        with self.assertRaises(ValueError):
            evaluate(get, [ROW], SHA, "alimbetov/RM")

    def test_api_failure(self):
        def get(_):
            raise OSError("unavailable")
        with self.assertRaises(OSError):
            evaluate(get, [ROW], SHA, "alimbetov/RM")

    def test_rerun_without_baseline_rejected(self):
        with self.assertRaisesRegex(ValueError, "RERUN_PROVENANCE"):
            check_gate(ROW, dict(RUN, run_attempt=2), [dict(JOB, id=11, run_attempt=2)], [ART], SHA)

    def rerun_fixture(self):
        run = dict(RUN, run_attempt=2, run_started_at="2026-11-27T03:00:00Z",
                   updated_at="2026-11-27T04:00:00Z")
        job = dict(JOB, id=11, run_attempt=2,
                   started_at="2026-11-27T03:01:00Z",
                   completed_at="2026-11-27T03:40:00Z")
        artifact = dict(ART, id=5, name=ART["name"] + "-attempt-2",
                        created_at="2026-11-27T03:30:00Z",
                        updated_at="2026-11-27T03:30:00Z")
        return run, job, artifact

    def test_full_rerun_attempt_bound_evidence(self):
        run, job, artifact = self.rerun_fixture()
        evidence = check_gate(ROW, run, [job], [ART, artifact], SHA, [JOB])
        self.assertEqual([5], evidence["artifactIds"])
        self.assertEqual([11], evidence["jobIds"])
        self.assertEqual(2, evidence["attempt"])
        self.assertEqual(artifact["digest"], evidence["artifactEvidence"][0]["digest"])

    def test_rerun_rejects_previous_artifact_and_partial_job_set(self):
        run, job, artifact = self.rerun_fixture()
        for archives in ([ART], [dict(artifact, created_at=ART["created_at"])],
                         [artifact, dict(artifact, id=6)]):
            with self.subTest(archives=archives), self.assertRaises(ValueError):
                check_gate(ROW, run, [job], archives, SHA, [JOB])
        with self.assertRaisesRegex(ValueError, "PARTIAL_RERUN"):
            check_gate(ROW, run, [job], [artifact], SHA,
                       [JOB, dict(JOB, id=12, name="other-required-job")])
        with self.assertRaisesRegex(ValueError, "PARTIAL_RERUN"):
            check_gate(ROW, run, [dict(job, id=JOB["id"])], [artifact], SHA, [JOB])

    def test_synthetic_rerun_job_id_does_not_prove_fresh_execution(self):
        run, job, artifact = self.rerun_fixture()
        carried = dict(job, started_at="2026-11-27T01:01:00Z",
                       completed_at="2026-11-27T01:40:00Z")
        with self.assertRaisesRegex(ValueError, "PARTIAL_RERUN_NOT_ADMITTED"):
            check_gate(ROW, run, [carried], [artifact], SHA, [JOB])
        for change, reason in (
                ({"started_at": None}, "RERUN_JOB_TIME_UNAVAILABLE"),
                ({"completed_at": "2026-11-27T04:01:00Z"}, "RERUN_JOB_TIME_SCOPE"),
                ({"completed_at": "2026-11-27T03:00:00Z"}, "RERUN_JOB_TIME_SCOPE")):
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, reason):
                check_gate(ROW, run, [dict(job, **change)], [artifact], SHA, [JOB])

    def test_live_rerun_attempt_endpoint_and_final_fence(self):
        run, job, artifact = self.rerun_fixture()
        def get(path):
            if "/branches/" in path:
                return {"commit": {"sha": SHA}}
            if "/workflows/" in path:
                return {"workflow_runs": [run]}
            if "/attempts/1/jobs?" in path:
                return {"jobs": [JOB]}
            if "/attempts/2/jobs?" in path:
                return {"jobs": [job]}
            if "/artifacts?" in path:
                return {"artifacts": [ART, artifact]}
            return run
        self.assertEqual([5], evaluate(get, [ROW], SHA, "alimbetov/RM")[0]["artifactIds"])

    def test_attempt_timestamp_endpoint_skew_and_fences(self):
        run, job, artifact = self.rerun_fixture()

        def observe(attempt_update, *, final_attempt_update=None, final_run_update=None,
                    artifact_update=None, attempt_changes=None):
            calls = {"attempt": 0, "run": 0}
            evidence = dict(artifact)
            if artifact_update:
                evidence["updated_at"] = artifact_update

            def get(path):
                if "/branches/" in path:
                    return {"commit": {"sha": SHA}}
                if "/workflows/" in path:
                    return {"workflow_runs": [run]}
                if "/attempts/1/jobs?" in path:
                    return {"jobs": [JOB]}
                if "/attempts/2/jobs?" in path:
                    return {"jobs": [job]}
                if "/artifacts?" in path:
                    return {"artifacts": [ART, evidence]}
                if path.endswith("/attempts/2"):
                    calls["attempt"] += 1
                    value = dict(run, updated_at=final_attempt_update
                                 if calls["attempt"] > 1 and final_attempt_update else attempt_update)
                    return dict(value, **(attempt_changes or {}))
                calls["run"] += 1
                return dict(run, updated_at=final_run_update or run["updated_at"])

            return evaluate(get, [ROW], SHA, "alimbetov/RM")

        for stamp in ("2026-11-27T04:00:01Z", "2026-11-27T03:59:59Z"):
            with self.subTest(stamp=stamp):
                self.assertEqual([5], observe(stamp)[0]["artifactIds"])
        with self.assertRaisesRegex(ValueError, "ATTEMPT_CHANGED"):
            observe("2026-11-27T04:00:01Z", final_attempt_update="2026-11-27T04:00:02Z")
        with self.assertRaisesRegex(ValueError, "RUN_CHANGED"):
            observe("2026-11-27T04:00:01Z", final_run_update="2026-11-27T04:00:02Z")
        with self.assertRaisesRegex(ValueError, "ARTIFACT_TIME_SCOPE"):
            observe("2026-11-27T04:00:01Z", artifact_update="2026-11-27T04:00:01Z")
        with self.assertRaisesRegex(ValueError, "ARTIFACT_TIME_SCOPE"):
            observe("2026-11-27T03:59:59Z", artifact_update="2026-11-27T04:00:00Z")
        with self.assertRaisesRegex(ValueError, "ATTEMPT_TIME_SCOPE"):
            observe("2026-11-27T02:59:59Z")
        with self.assertRaisesRegex(ValueError, "INVALID_TIMESTAMP"):
            observe("2026-11-27T04:00:01")
        for change in ({"head_sha": "b"*40}, {"run_attempt": 1},
                       {"repository": {"id": 8}}, {"conclusion": "failure"},
                       {"run_started_at": "2026-11-27T03:00:01Z"}):
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, "ATTEMPT_IDENTITY"):
                observe("2026-11-27T04:00:01Z", attempt_changes=change)

    def test_attempt_endpoint_mismatch_denied(self):
        run, _, _ = self.rerun_fixture()
        def get(path):
            if "/branches/" in path:
                return {"commit": {"sha": SHA}}
            if "/workflows/" in path:
                return {"workflow_runs": [run]}
            return dict(run, run_attempt=1)
        with self.assertRaisesRegex(ValueError, "ATTEMPT_IDENTITY"):
            evaluate(get, [ROW], SHA, "alimbetov/RM")

    def test_artifact_provenance(self):
        for change in ({"workflow_run": dict(ART["workflow_run"], head_sha="b"*40)},
                       {"workflow_run": dict(ART["workflow_run"], id=2)},
                       {"digest": "unknown"}, {"created_at": "2026-11-26T01:00:00Z"}):
            with self.assertRaises(ValueError):
                check_gate(ROW, RUN, [JOB], [dict(ART, **change)], SHA)

    def fixture(self, stale=False, rerun=False, replacement=False, artifact_change=False):
        calls = {"branch": 0, "list": 0, "artifacts": 0}
        def get(path):
            if "/branches/" in path:
                calls["branch"] += 1
                return {"commit": {"sha": "b"*40 if stale and calls["branch"] > 1 else SHA}}
            if "/workflows/" in path:
                calls["list"] += 1
                return {"workflow_runs": [dict(RUN, id=2) if replacement and calls["list"] > 1 else RUN]}
            if "/jobs?" in path:
                return {"jobs": [JOB]}
            if "/artifacts?" in path:
                calls["artifacts"] += 1
                return {"artifacts": [dict(ART, id=8) if artifact_change and calls["artifacts"] > 1 else ART]}
            return dict(RUN, run_attempt=2) if rerun else RUN
        return get

    def test_complete_api_observation(self):
        result = evaluate(self.fixture(), [ROW], SHA, "alimbetov/RM")
        self.assertEqual([4], result[0]["artifactIds"])

    def test_final_branch_fence(self):
        with self.assertRaisesRegex(ValueError, "STALE_SHA"):
            evaluate(self.fixture(stale=True), [ROW], SHA, "alimbetov/RM")

    def test_rerun_race(self):
        with self.assertRaisesRegex(ValueError, "RUN_CHANGED"):
            evaluate(self.fixture(rerun=True), [ROW], SHA, "alimbetov/RM")

    def test_new_run_race(self):
        with self.assertRaisesRegex(ValueError, "RUN_CHANGED"):
            evaluate(self.fixture(replacement=True), [ROW], SHA, "alimbetov/RM")

    def test_artifact_replacement_race(self):
        with self.assertRaisesRegex(ValueError, "ARTIFACT_CHANGED"):
            evaluate(self.fixture(artifact_change=True), [ROW], SHA, "alimbetov/RM")

if __name__ == "__main__":
    unittest.main()

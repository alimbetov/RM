import copy
import unittest
from unittest.mock import patch
import rm_ci_single_pg_contract as old
import rm_ci_canonical_single_pg as canonical

class CanonicalTests(unittest.TestCase):
    def setUp(self):
        self.f = old.Tests(methodName="test_valid_counted_once")
        self.f.setUp()
        self.addCleanup(self.f.doCleanups)
        self.data = self.f.s.read_bytes()
        self.gate = {"name": old.DOMAIN, "sha": self.f.sha, "qualificationState": "READY",
                     "status": "completed", "conclusion": "success", "id": 100, "run_attempt": 1,
                     "jobs": [{"name": "postgres-integration", "id": 101, "runAttempt": 1,
                               "status": "completed", "conclusion": "success", "skippedSteps": []}]}
        self.artifact = {"name": canonical.ARTIFACT, "publishedName": canonical.ARTIFACT,
                         "id": 102, "digest": "sha256:" + old.digest(self.data)}
        expected = patch.object(canonical, "EXPECTED", old.inspect(self.f.sf, "surefire-reports/")[2])
        expected.start()
        self.addCleanup(expected.stop)

    def check(self):
        return canonical.verify_canonical_archive(self.data, self.f.sha, self.gate, self.artifact)

    def test_single_physical_producer(self):
        r = self.check()
        self.assertEqual(r["countedFullExecutions"], 1)
        self.assertEqual(r["logicalConsumers"], {"DOMAIN_FULL_PG": 102, "QR_FULL_PG": 102})
        self.assertEqual(r["admission"], "TECHNICAL_EVIDENCE_ONLY")

    def reject(self):
        with self.assertRaises((ValueError, KeyError)):
            self.check()

    def test_wrong_sha(self):
        self.gate["sha"] = "b"*40
        self.reject()

    def test_wrong_run(self):
        self.gate["id"] = 99
        self.reject()

    def test_skipped_step(self):
        self.gate["jobs"][0]["skippedSteps"] = ["Seal unified raw evidence"]
        self.reject()

    def test_duplicate_job(self):
        self.gate["jobs"].append(copy.copy(self.gate["jobs"][0]))
        self.reject()

    def test_wrong_attempt(self):
        self.gate["run_attempt"] = 2
        self.artifact["publishedName"] += "-attempt-2"
        self.gate["jobs"][0]["runAttempt"] = 2
        self.reject()

    def test_digest_mismatch(self):
        self.artifact["digest"] = "sha256:" + "0"*64
        self.reject()

    def test_baseline_drift(self):
        with patch.object(canonical, "EXPECTED", {}):
            self.reject()

    def test_missing_qr_report(self):
        self.f.sf.pop("qr07-full-pg/returns-r19-native.json")
        self.f.seal()
        self.data = self.f.s.read_bytes()
        self.artifact["digest"] = "sha256:" + old.digest(self.data)
        self.reject()

    def test_seal_tamper(self):
        self.f.sf[old.SEAL] = b"{}"
        self.data = self.f.write("tampered.zip", self.f.sf).read_bytes()
        self.artifact["digest"] = "sha256:" + old.digest(self.data)
        self.reject()

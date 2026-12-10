"""Source-bound canonical aggregation tests; no network or database."""
import copy
import io
import json
import unittest
import zipfile
from unittest.mock import patch

import rm_ci_pg_canonical_shards as c
import test_rm_ci_pg_shard as fixture

class CanonicalShardTests(unittest.TestCase):
    def setUp(self):
        self.f = fixture.ShardContractTests(methodName="test_valid_union")
        self.f.setUp()
        self.addCleanup(self.f.doCleanups)
        self.sha, self.run, self.attempt = self.f.sha, int(self.f.run), 1
        self.repo = {"full_name": c.REPO, "id": 17}
        self.run_data = {"id": self.run, "run_attempt": 1, "head_sha": self.sha,
                         "head_branch": "base_dev", "event": "push", "path": c.WORKFLOW,
                         "repository": self.repo, "head_repository": dict(self.repo),
                         "status": "completed", "conclusion": "success",
                         "run_started_at": self.ts(0), "updated_at": self.ts(9)}
        self.jobs, self.artifacts, self.raw = [], [], {}
        for i,key in enumerate(c.SHARDS, 1):
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w") as z:
                for n,b in self.f.archives[key].items():
                    z.writestr(n,b)
            self.raw[100+i] = buf.getvalue()
            self.jobs.append(self.job(10+i,"pg-shard-"+key,
                                      "Execute isolated PostgreSQL shard","Publish sealed shard evidence"))
            self.artifacts.append(self.artifact(100+i,
                f"rm-pg-shard-{self.sha}-{key}-attempt-1",self.raw[100+i]))
        self.jobs.append(self.job(20,"postgres-integration",
            "Assemble canonical source-bound PostgreSQL evidence","Upload PostgreSQL test results"))
        self.artifacts.append(self.artifact(200,"kms-postgres-surefire",b"aggregate"))
        expected = patch.object(c, "EXPECTED", self.f.check()[2])
        expected.start()
        self.addCleanup(expected.stop)

    @staticmethod
    def ts(n):
        return f"2026-01-01T00:00:0{n}Z"

    def job(self, jid, name, execute, publish):
        return {"id": jid,"name": name,"head_sha": self.sha,"run_id": self.run,
                "run_attempt": 1,"status": "completed","conclusion": "success",
                "started_at": self.ts(1),"completed_at": self.ts(8),"steps": [
                    {"name": execute,"conclusion": "success","started_at": self.ts(2),"completed_at": self.ts(5)},
                    {"name": publish,"conclusion": "success","started_at": self.ts(5),"completed_at": self.ts(7)}]}

    def artifact(self, aid, name, data):
        return {"id": aid,"name": name,"expired": False,"size_in_bytes": len(data),
                "digest": "sha256:"+c.digest(data),"created_at":self.ts(6),"updated_at":self.ts(6),
                "workflow_run":{"id":self.run,"head_sha":self.sha,"head_branch":"base_dev",
                                "repository_id":17,"head_repository_id":17}}

    def get(self, path):
        if path.endswith("/branches/base_dev"):
            return {"commit":{"sha":self.sha}}
        if "/jobs?" in path:
            return {"total_count":len(self.jobs),"jobs":self.jobs}
        if "/artifacts?" in path:
            return {"total_count":len(self.artifacts),"artifacts":self.artifacts}
        return self.run_data

    def snapshot(self):
        return c.snapshot(self.get,self.sha,self.run,self.attempt,True)

    def project(self):
        return c.project(self.f.plan,self.snapshot(),lambda aid:self.raw[aid],
                         self.sha,self.run,self.attempt)

    def rejects(self):
        with self.assertRaises((ValueError,KeyError)):
            self.project()

    def test_actual_source_projection_contract(self):
        files, proof = self.project()
        self.assertEqual(proof["union"]["executions"],3)
        self.assertEqual(len(proof["sources"]),3)
        self.assertEqual(proof["countedFullExecutions"],1)
        self.assertEqual(json.loads(files[c.SOURCE]),proof)
        self.assertIn("qr07-full-pg/shard-role/pg-3.log",files)

    def test_missing_source(self):
        self.artifacts.pop(0)
        self.rejects()

    def test_duplicate_source_artifact(self):
        self.artifacts[1]["id"] = self.artifacts[0]["id"]
        self.rejects()

    def test_duplicate_source_job(self):
        self.jobs[1]["id"] = self.jobs[0]["id"]
        self.rejects()

    def test_wrong_source_workflow(self):
        self.run_data["path"] = ".github/workflows/rm-unified-pg-shadow.yml"
        self.rejects()

    def test_wrong_sha(self):
        self.run_data["head_sha"] = "f"*40
        self.rejects()

    def test_wrong_attempt(self):
        self.jobs[1]["run_attempt"] = 2
        self.rejects()

    def test_carried_job(self):
        self.run_data["run_started_at"] = self.ts(2)
        self.rejects()

    def test_wrong_repository(self):
        self.artifacts[1]["workflow_run"]["head_repository_id"] = 18
        self.rejects()

    def test_missing_successful_source_step(self):
        self.jobs[0]["steps"][0]["conclusion"] = "skipped"
        self.rejects()

    def test_artifact_timestamp_drift(self):
        self.artifacts[0]["created_at"] = self.ts(4)
        self.rejects()

    def test_raw_archive_tampering(self):
        self.raw[101] += b"x"
        self.rejects()

    def test_incomplete_workflow_not_admitted(self):
        self.run_data["status"] = "in_progress"
        self.rejects()
        self.assertEqual(len(c.snapshot(self.get,self.sha,self.run,1,False)),3)

    def test_aggregate_metadata(self):
        self.assertEqual(c.validate_aggregate(self.get,self.sha,self.run,1,200,20)["jobId"],20)

    def test_aggregate_missing_step(self):
        self.jobs[-1]["steps"][0]["conclusion"] = "skipped"
        with self.assertRaises(ValueError):
            c.validate_aggregate(self.get,self.sha,self.run,1,200,20)

    def test_aggregate_artifact_wrong_job_time(self):
        self.artifacts[-1]["created_at"] = self.ts(1)
        with self.assertRaises(ValueError):
            c.validate_aggregate(self.get,self.sha,self.run,1,200,20)

    def test_projected_bytes_must_match_source(self):
        files,_ = self.project()
        combined = dict(files)
        combined[c.RETURNS] = b'{}'
        combined[c.SEAL] = b'{}'
        with patch.object(c,"native_returns",return_value={}):
            c.compare_projection(combined,files)
            n = next(n for n in files if n.endswith(".xml"))
            combined[n] += b" "
            with self.assertRaises(ValueError):
                c.compare_projection(combined,files)

    def test_extra_or_missing_projected_file(self):
        files,_ = self.project()
        combined = dict(files)
        combined[c.RETURNS] = b'{}'
        combined[c.SEAL] = b'{}'
        combined.pop(c.SOURCE)
        with self.assertRaises(ValueError):
            c.compare_projection(combined,files)

    def test_forged_derived_returns(self):
        files,_ = self.project()
        combined = dict(files)
        combined[c.RETURNS] = b'{"forged":true}'
        combined[c.SEAL] = b'{}'
        with patch.object(c,"native_returns",return_value={}):
            with self.assertRaises(ValueError):
                c.compare_projection(combined,files)

if __name__ == "__main__":
    unittest.main()

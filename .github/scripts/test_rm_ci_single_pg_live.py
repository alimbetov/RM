import unittest
from rm_ci_single_pg_live import head_fence, select_run, ready_run, reconcile
import rm_ci_single_pg_contract as contract

SHA = "a"*40
PATH = ".github/workflows/rm-unified-pg-shadow.yml"

class LiveTests(unittest.TestCase):
    def test_no_run(self):
        self.assertIsNone(select_run({"total_count":0,"workflow_runs":[]}, SHA))
    def test_incomplete_listing(self):
        with self.assertRaises(ValueError):
            select_run({"total_count":2,"workflow_runs":[]}, SHA)
    def test_duplicate(self):
        r={"head_sha":SHA,"head_branch":"base_dev","event":"push","path":PATH}
        with self.assertRaises(ValueError):
            select_run({"total_count":2,"workflow_runs":[r,r]}, SHA)
    def test_stale_head(self):
        with self.assertRaises(ValueError):
            head_fence(lambda p: {"commit":{"sha":"b"*40}}, SHA)
    def test_producer_failure(self):
        r={"id":7,"head_sha":SHA,"head_branch":"base_dev","event":"push","path":PATH}
        def get(p):
            if p.startswith("/actions/workflows/"): return {"total_count":1,"workflow_runs":[r]}
            if p.startswith("/branches/"): return {"commit":{"sha":SHA}}
            return dict(r,status="completed",conclusion="failure")
        with self.assertRaises(ValueError): ready_run(get,SHA,lambda s:None)
    def test_deadline(self):
        r={"id":7,"head_sha":SHA,"head_branch":"base_dev","event":"push","path":PATH}
        def get(p):
            if p.startswith("/actions/workflows/"): return {"total_count":1,"workflow_runs":[r]}
            if p.startswith("/branches/"): return {"commit":{"sha":SHA}}
            return dict(r,status="in_progress",conclusion=None)
        waits=[]
        with self.assertRaises(ValueError): ready_run(get,SHA,waits.append)
        self.assertEqual(waits,[30]*16)
    def test_live_projection_and_attempt_drift(self):
        f=contract.Tests(methodName="test_valid_counted_once")
        f.setUp()
        self.addCleanup(f.doCleanups)
        gates={g["id"]:g for g in f.m["required"]}
        def get(p):
            if p.startswith("/branches/"): return {"commit":{"sha":f.sha}}
            if p.startswith("/actions/workflows/"): return {"total_count":1,"workflow_runs":[f.run]}
            if "/jobs?" in p: return f.jobs
            if "/artifacts?" in p: return f.artifacts
            rid=int(p.rsplit("/",1)[1])
            if rid==100: return f.run
            g=gates[rid]
            return {"id":rid,"head_sha":f.sha,"head_branch":"base_dev","event":"push","name":g["name"],
                    "run_attempt":g["run_attempt"],"status":"completed","conclusion":"success"}
        refs={a["id"]:a["name"] for g in f.m["required"] for a in g["verifiedArtifacts"]}
        def download(p):
            aid=int(p.split("/")[-2])
            if aid==102: return f.s.read_bytes()
            return (f.d if refs[aid]=="kms-postgres-surefire" else f.q).read_bytes()
        result=reconcile(get,download,f.m,f.sha,lambda s:None)
        self.assertEqual(result["liveStatus"],"PASS")
        self.assertEqual(result["countedFullExecutions"],1)
        self.assertEqual(result["admission"],"NOT_ADMITTED")
        def drift(p):
            r=get(p)
            if p=="/actions/runs/1": return dict(r,run_attempt=2)
            return r
        with self.assertRaises(ValueError): reconcile(drift,download,f.m,f.sha,lambda s:None)

if __name__=="__main__": unittest.main()

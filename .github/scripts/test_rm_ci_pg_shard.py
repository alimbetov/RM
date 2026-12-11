import copy
import json
import unittest
from unittest.mock import patch
import rm_ci_pg_shard as shard
from rm_ci_single_pg_contract import digest, inspect

class ShardContractTests(unittest.TestCase):
    def setUp(self):
        self.sha = "a"*40
        self.run = "42"
        self.attempt = "1"
        self.plan = {"assignmentSha256": "b"*64, "shards": {}, "expected": {}}
        self.archives = {}
        merged = {}
        for i in range(1,4):
            key = "pg-"+str(i)
            suite = "C"+str(i)
            member = "surefire-reports/TEST-"+suite+".xml"
            xml = ('<testsuite name="'+suite+'" tests="1" errors="0" failures="0" skipped="0">'
                   '<testcase classname="'+suite+'" name="test"/></testsuite>').encode()
            raw = {member:xml, "qr07-full-pg/exact-sha.txt":self.sha.encode(),
                   "qr07-full-pg/console.log":b"BUILD SUCCESS", shard.ROLE:b"SQL OK\nRM_SHARD_SQL_ROLE_GATE_PASS\n"}
            if i == 3:
                raw["qr07-full-pg/native-openapi/native.json"] = b"{}"
            counts = inspect(raw,"surefire-reports/")[2]
            self.plan["shards"][key] = [suite]
            self.plan["expected"][key] = counts
            self.archives[key] = raw
            self.reseal(key)
            merged[member] = xml
        fixture = patch.object(shard,"EXPECTED",inspect(merged,"surefire-reports/")[2])
        fixture.start()
        self.addCleanup(fixture.stop)

    def reseal(self,key):
        f = self.archives[key]
        f.pop(shard.SEAL,None)
        doc = {"schema":"RM-CI-PG-SHARD-SEAL/v1","repository":shard.REPO,
               "sha":self.sha,"runId":self.run,"attempt":self.attempt,"shard":key,
               "planSha256":self.plan["assignmentSha256"],
               "testCounts":self.plan["expected"][key],
               "files":{n:digest(b) for n,b in f.items()},"admission":"NOT_ADMITTED"}
        f[shard.SEAL] = json.dumps(doc).encode()

    def check(self):
        return shard.union(self.plan,self.archives,self.sha,self.run,self.attempt)

    def reject(self):
        with self.assertRaises((ValueError,KeyError)):
            self.check()

    def test_valid_union(self):
        self.assertEqual(self.check()[2]["executions"],3)

    def test_missing_shard(self):
        del self.archives["pg-1"]
        self.reject()

    def test_foreign_shard(self):
        self.archives["pg-4"] = self.archives["pg-1"]
        self.reject()

    def test_swapped_shards(self):
        self.archives["pg-1"],self.archives["pg-2"] = self.archives["pg-2"],self.archives["pg-1"]
        self.reject()

    def test_wrong_run(self):
        self.run = "43"
        self.reject()

    def test_wrong_attempt(self):
        self.attempt = "2"
        self.reject()

    def test_wrong_sha(self):
        self.sha = "c"*40
        self.reject()

    def test_outcome_drift_even_resealed(self):
        raw = self.archives["pg-1"]
        n = "surefire-reports/TEST-C1.xml"
        raw[n] = raw[n].replace(b'skipped="0"',b'skipped="1"').replace(b' name="test"/>',b' name="test"><skipped/></testcase>')
        self.reseal("pg-1")
        self.reject()

    def test_missing_role_even_resealed(self):
        del self.archives["pg-2"][shard.ROLE]
        self.reseal("pg-2")
        self.reject()

    def test_missing_role_success_marker_even_resealed(self):
        self.archives['pg-2'][shard.ROLE] = b'partial SQL output'
        self.reseal('pg-2')
        self.reject()

    def test_missing_native_export_even_resealed(self):
        del self.archives["pg-3"]["qr07-full-pg/native-openapi/native.json"]
        self.reseal("pg-3")
        self.reject()

    def test_tampered_console(self):
        self.archives["pg-1"]["qr07-full-pg/console.log"] = b"edited"
        self.reject()

    def test_duplicate_raw_path(self):
        for key in ("pg-1","pg-2"):
            self.archives[key]["surefire-reports/shared.txt"] = b"duplicate"
            self.reseal(key)
        self.reject()

if __name__ == "__main__":
    unittest.main()

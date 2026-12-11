import hashlib
import io
import json
import unittest
import zipfile
from verify_rm_management_admission import ROOT, archive, bound, crosswalk, member, xml_cases, verify_upgrade

SHA="a"*40

def bundle(files):
    out=io.BytesIO()
    with zipfile.ZipFile(out,"w") as z:
        for name,data in files.items():
            z.writestr(name,data)
    return out.getvalue()

class ManagementAdmissionTest(unittest.TestCase):
    def test_repository_crosswalk(self):
        report=crosswalk(ROOT,SHA)
        self.assertEqual(13,report["staged"])
        self.assertEqual(13,report["stagedFasRegistered"])
        self.assertEqual("HOLD",report["productionAdmission"])
        self.assertTrue(all(x["currentRuntime"]=="NOT_ASSERTED" for x in report["operations"]))

    def test_archive_and_identity(self):
        data=bundle({"evidence.json":"{}"})
        with self.assertRaisesRegex(ValueError,"ARCHIVE_DIGEST"):
            archive(data,"sha256:"+"0"*64)
        z=archive(data,"sha256:"+hashlib.sha256(data).hexdigest())
        self.assertEqual(b"{}",member(z,"evidence.json"))
        with self.assertRaises(ValueError):
            member(z,"missing.json")
        with self.assertRaises(ValueError):
            bound({"sha":SHA,"run_id":"2","attempt":"1"},SHA,2,2)

    def test_duplicate_basename(self):
        z=zipfile.ZipFile(io.BytesIO(bundle({"a/evidence.json":"{}","b/evidence.json":"{}"})))
        with self.assertRaises(ValueError):
            member(z,"evidence.json")

    def test_xml_skip_and_failure(self):
        for tag in ("failure","error","skipped","flakyFailure","rerunError"):
            with self.subTest(tag=tag),self.assertRaises(ValueError):
                xml_cases(f'<testsuite tests="1"><testcase classname="A" name="B"><{tag}/></testcase></testsuite>'.encode())

    def test_upgrade_scope(self):
        files={name:f'<testsuite tests="1"><testcase classname="Upgrade" name="{case}"/></testsuite>'.encode()
               for name,case in (("seed.xml","seedBefore0294Pg"),("upgrade.xml","historicalIntentsFailClosedAfter0294Pg"))}
        files["evidence.json"]=json.dumps({"sha":SHA,"run_id":"2","attempt":"1",
            "xml_sha256":{name:hashlib.sha256(data).hexdigest() for name,data in files.items()}})
        files["sha.txt"]=SHA
        z=zipfile.ZipFile(io.BytesIO(bundle(files)))
        self.assertEqual({"testcases":2},verify_upgrade(z,SHA,2,1))
        with self.assertRaises(ValueError):
            verify_upgrade(z,SHA,2,2)

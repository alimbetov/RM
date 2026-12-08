import unittest
import xml.etree.ElementTree as ET
from verify_rm_management_http_evidence import qualify

class EvidenceTest(unittest.TestCase):
    def setUp(self):
        self.spec = {"x-rm-admission": "HOLD", "paths": {"/jobs": {"get": {"operationId": "listJobs"}, "post": {"operationId": "createJob"}}}}
        self.case = ET.Element("testcase", classname="Owner", name="test")
        self.out = ET.SubElement(self.case, "system-out")
        self.out.text = "log\nRM-MGMT-HTTP listJobs\nRM-MGMT-HTTP createJob\n"

    def run_gate(self):
        return qualify(self.spec, self.case, "Owner", "test", 2)

    def test_success(self):
        self.assertEqual("POST", self.run_gate()["createJob"]["method"])

    def test_missing_duplicate_unknown_and_prefix(self):
        for value in ("RM-MGMT-HTTP listJobs", "RM-MGMT-HTTP listJobs\nRM-MGMT-HTTP listJobs",
                      "RM-MGMT-HTTP listJobs\nRM-MGMT-HTTP createJob\nRM-MGMT-HTTP unknown",
                      "prefix RM-MGMT-HTTP listJobs\nRM-MGMT-HTTP createJob"):
            with self.subTest(value=value):
                self.out.text = value
                with self.assertRaises(ValueError):
                    self.run_gate()

    def test_failed_skipped_flaky(self):
        for tag in ("failure", "error", "skipped", "flakyFailure", "rerunError"):
            with self.subTest(tag=tag):
                node = ET.SubElement(self.case, tag)
                with self.assertRaises(ValueError):
                    self.run_gate()
                self.case.remove(node)

    def test_wrong_case_and_stderr(self):
        self.case.set("classname", "Other")
        with self.assertRaises(ValueError):
            self.run_gate()
        self.case.set("classname", "Owner")
        self.out.tag = "system-err"
        with self.assertRaises(ValueError):
            self.run_gate()

    def test_duplicate_contract_operation(self):
        self.spec["paths"]["/other"] = {"get": {"operationId": "listJobs"}}
        with self.assertRaises(ValueError):
            self.run_gate()

    def test_active_contract_not_candidate(self):
        self.spec["x-rm-admission"] = "ACTIVE"
        with self.assertRaises(ValueError):
            self.run_gate()

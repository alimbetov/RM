"""Synthetic unit tests of the FAS evidence gate, not domain qualification."""
import json
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

from verify_fas_storefront_pg import EXPECTED_NATIVE_ROUTES, REAL_REQUIRED, REQUIRED, verify

SHA = "a" * 40


class EvidenceGateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.evidence = self.root / "storefront"
        self.evidence.mkdir()
        (self.root / "exact-sha.txt").write_text(SHA)
        (self.evidence / "exact-sha.txt").write_text(SHA)
        self.recon = self.evidence / "native-openapi" / "rm-native-v1-reconciliation.json"
        self.recon.parent.mkdir()
        self.inventory = {"productionAdmission": "HOLD", "operations": {
            key: {"contractStatus": "REVIEWED_DOCUMENT", "transportAdmission": "SESSION"}
            for key in EXPECTED_NATIVE_ROUTES}}
        self.write_inventory()
        for cls, names in (REQUIRED | REAL_REQUIRED).items():
            suite = ET.Element("testsuite", name=cls, failures="0", errors="0")
            for name in names:
                ET.SubElement(suite, "testcase", classname=cls, name=name)
            ET.ElementTree(suite).write(self.report(cls))

    def report(self, cls):
        return self.evidence / ("TEST-" + cls + ".xml")

    def write_inventory(self):
        self.recon.write_text(json.dumps(self.inventory))

    def check(self, real=False):
        return verify(self.evidence, SHA, "123", "1", real)

    def modify_case(self, operation):
        cls = next(iter(REQUIRED))
        path = self.report(cls)
        suite = ET.parse(path).getroot()
        operation(suite, suite.find("testcase"))
        ET.ElementTree(suite).write(path)

    def test_valid_pg_is_bounded_evidence_not_audited(self):
        result = self.check()
        self.assertEqual(result["requiredCases"], 20)
        self.assertEqual(result["status"], "PG_REQUIRED_CASES_PASSED")
        self.assertEqual(result["businessAuditStatus"], "NOT_ASSERTED")
        self.assertEqual(result["productionAdmission"], "HOLD")

    def test_valid_real_is_separate_evidence(self):
        result = self.check(True)
        self.assertEqual(result["requiredCases"], 1)
        self.assertEqual(result["status"], "REAL_INFRA_REQUIRED_CASES_PASSED")
        self.assertEqual(result["businessAuditStatus"], "NOT_ASSERTED")

    def test_skipped_case_invalidates_prior_result(self):
        self.check()
        self.modify_case(lambda suite, case: ET.SubElement(case, "skipped"))
        with self.assertRaises(ValueError):
            self.check()
        self.assertFalse((self.evidence / "fas-storefront-pg-evidence.json").exists())

    def test_missing_case(self):
        self.modify_case(lambda suite, case: suite.remove(case))
        with self.assertRaises(ValueError):
            self.check()

    def test_duplicate_case(self):
        self.modify_case(lambda suite, case: suite.append(case))
        with self.assertRaises(ValueError):
            self.check()

    def test_failed_case(self):
        self.modify_case(lambda suite, case: ET.SubElement(case, "failure"))
        with self.assertRaises(ValueError):
            self.check()

    def test_wrong_sha(self):
        (self.root / "exact-sha.txt").write_text("b" * 40)
        with self.assertRaises(ValueError):
            self.check()

    def test_same_count_different_route(self):
        self.inventory["operations"].pop(next(iter(EXPECTED_NATIVE_ROUTES)))
        self.inventory["operations"]["GET /api/v1/tenants/{tenantId}/storefront/fake"] = {
            "contractStatus": "REVIEWED_DOCUMENT", "transportAdmission": "SESSION"}
        self.write_inventory()
        with self.assertRaises(ValueError):
            self.check()

    def test_unreviewed_route(self):
        self.inventory["operations"][next(iter(EXPECTED_NATIVE_ROUTES))]["contractStatus"] = "STRUCTURAL_DRAFT"
        self.write_inventory()
        with self.assertRaises(ValueError):
            self.check()

    def test_wrong_transport_admission(self):
        self.inventory["operations"][next(iter(EXPECTED_NATIVE_ROUTES))]["transportAdmission"] = "PUBLIC"
        self.write_inventory()
        with self.assertRaises(ValueError):
            self.check()

    def test_missing_real_report(self):
        self.report(next(iter(REAL_REQUIRED))).unlink()
        with self.assertRaises(FileNotFoundError):
            self.check(True)


if __name__ == "__main__":
    unittest.main()

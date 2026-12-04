import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
from rm_seller_edit_evidence import REQUIRED_FULL, REQUIRED_SHORT, verify_reports


class SellerEditEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.cls, self.method = sorted(REQUIRED_FULL)[0]
        self.report = self.directory / ("TEST-" + self.cls + ".xml")
        for cls in sorted({cls for cls, _ in REQUIRED_FULL}):
            methods = sorted(name for owner, name in REQUIRED_FULL if owner == cls)
            root = ET.Element("testsuite", name=cls, tests=str(len(methods)),
                              failures="0", errors="0", skipped="0")
            for method in methods:
                ET.SubElement(root, "testcase", classname=cls, name=method)
            ET.ElementTree(root).write(self.directory / ("TEST-" + cls + ".xml"))

    def change(self, action):
        root = ET.parse(self.report).getroot()
        case = next(c for c in root if c.get("name") == self.method)
        action(root, case)
        ET.ElementTree(root).write(self.report)

    def test_exact_contract(self):
        self.assertEqual(38, len(REQUIRED_FULL))
        self.assertEqual(38, len(REQUIRED_SHORT))
        self.assertEqual(38, verify_reports(self.directory))

    def test_missing_suite(self):
        self.report.unlink()
        with self.assertRaises(OSError):
            verify_reports(self.directory)

    def test_missing_method(self):
        def remove(root, case):
            root.remove(case)
            root.set("tests", str(len(root)))
        self.change(remove)
        with self.assertRaisesRegex(ValueError, "MISSING_REQUIRED"):
            verify_reports(self.directory)

    def test_skipped_method(self):
        def skip(root, case):
            ET.SubElement(case, "skipped")
            root.set("skipped", "1")
        self.change(skip)
        with self.assertRaisesRegex(ValueError, "REQUIRED_NOT_PASS"):
            verify_reports(self.directory)

    def test_failed_method(self):
        def fail(root, case):
            ET.SubElement(case, "failure")
            root.set("failures", "1")
        self.change(fail)
        with self.assertRaisesRegex(ValueError, "REQUIRED_NOT_PASS"):
            verify_reports(self.directory)

    def test_wrong_class(self):
        self.change(lambda root, case: case.set("classname", "foreign.Other"))
        with self.assertRaisesRegex(ValueError, "CASE_IDENTITY"):
            verify_reports(self.directory)

    def test_duplicate_method(self):
        def duplicate(root, case):
            ET.SubElement(root, "testcase", name=self.method, classname=self.cls)
            root.set("tests", str(len(root)))
        self.change(duplicate)
        with self.assertRaisesRegex(ValueError, "CASE_IDENTITY"):
            verify_reports(self.directory)

    def test_inconsistent_counter(self):
        self.change(lambda root, case: root.set("tests", "999"))
        with self.assertRaisesRegex(ValueError, "COUNTER_MISMATCH"):
            verify_reports(self.directory)

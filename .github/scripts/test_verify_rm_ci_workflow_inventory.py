import copy
import json
import unittest
import shutil
import tempfile
from pathlib import Path
from sync_rm_ci_workflow_inventory import synchronize
from verify_rm_ci_workflow_inventory import ROOT, REGISTRY, verify

class WorkflowInventoryTest(unittest.TestCase):
    def setUp(self):
        self.registry = json.loads((ROOT / REGISTRY).read_text())

    def test_current_inventory(self):
        self.assertEqual([], verify(ROOT, self.registry))

    def test_missing_workflow_rejected(self):
        self.registry["workflows"].pop()
        self.assertTrue(verify(ROOT, self.registry))

    def test_duplicate_rejected(self):
        self.registry["workflows"].append(copy.deepcopy(self.registry["workflows"][0]))
        self.assertTrue(verify(ROOT, self.registry))

    def test_stale_blob_rejected(self):
        self.registry["workflows"][0]["reviewedBlob"] = "0" * 40
        self.assertTrue(verify(ROOT, self.registry))

    def test_skip_rejected(self):
        self.registry["workflows"][0]["decision"] = "NOT_REQUIRED"
        self.assertTrue(verify(ROOT, self.registry))

    def test_release_gate_removal_rejected(self):
        next(r for r in self.registry["workflows"] if r["mandatoryRelease"])["mandatoryRelease"] = False
        self.assertTrue(verify(ROOT, self.registry))

    def test_admission_escalation_rejected(self):
        self.registry["admission"] = "PASS"
        self.assertTrue(verify(ROOT, self.registry))


class WorkflowInventorySyncTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        shutil.copytree(ROOT / ".github/workflows", self.root / ".github/workflows")
        self.registry = json.loads((ROOT / REGISTRY).read_text())
        self.path = ".github/workflows/rm-intelligence-a1-schema.yml"

    def change(self, path):
        with (self.root / path).open("a") as file:
            file.write("\n# reviewed fixture change\n")

    def test_only_explicit_blob_changes(self):
        self.change(self.path)
        original = copy.deepcopy(self.registry)
        result = synchronize(self.root, self.registry, [self.path])
        self.assertEqual([], verify(self.root, result))
        self.assertEqual(original, self.registry)
        expected = copy.deepcopy(original)
        row = next(r for r in result["workflows"] if r["path"] == self.path)
        next(r for r in expected["workflows"] if r["path"] == self.path)["reviewedBlob"] = row["reviewedBlob"]
        self.assertNotEqual(expected, original)
        self.assertEqual(expected, result)

    def test_unlisted_drift_rejected(self):
        self.change(self.path)
        self.change(".github/workflows/rm-development-admission.yml")
        with self.assertRaisesRegex(ValueError, "all workflow drift"):
            synchronize(self.root, self.registry, [self.path])

    def test_unknown_and_duplicate_paths_rejected(self):
        self.change(self.path)
        for paths in ([self.path, self.path], [".github/workflows/missing.yml"]):
            with self.subTest(paths=paths), self.assertRaises(ValueError):
                synchronize(self.root, self.registry, paths)

    def test_new_or_deleted_workflow_rejected(self):
        self.change(self.path)
        new = self.root / ".github/workflows/new.yml"
        new.write_text("name: new\n")
        with self.assertRaisesRegex(ValueError, "Workflow set changed"):
            synchronize(self.root, self.registry, [self.path])
        new.unlink()
        (self.root / ".github/workflows/rm-development-admission.yml").unlink()
        with self.assertRaisesRegex(ValueError, "Workflow set changed"):
            synchronize(self.root, self.registry, [self.path])

    def test_policy_change_rejected(self):
        self.change(self.path)
        self.registry["reuse"] = "ALLOWED"
        with self.assertRaisesRegex(ValueError, "may not authorize"):
            synchronize(self.root, self.registry, [self.path])

    def test_no_drift_rejected(self):
        with self.assertRaisesRegex(ValueError, "all workflow drift"):
            synchronize(self.root, self.registry, [self.path])

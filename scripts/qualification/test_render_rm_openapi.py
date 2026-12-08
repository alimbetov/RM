import json
import tempfile
import unittest
from pathlib import Path
from render_rm_openapi import public_base, render


class RenderRmOpenApiTest(unittest.TestCase):
    def test_base(self):
        self.assertEqual("http://localhost:8080", public_base({}))
        self.assertEqual("https://rm.example.kz/rm", public_base({
            "RM_HOSTNAME": "rm.example.kz", "RM_URL_SCHEME": "https",
            "RM_URL_PORT": "443", "RM_CONTEXT_PATH": "/rm"}))
        self.assertEqual("http://localhost:9090", public_base({"SERVER_PORT": "9090"}))
        for env in ({"RM_HOSTNAME": "a@evil.test"}, {"RM_CONTEXT_PATH": "/../rm"},
                    {"RM_URL_PORT": "0"}, {"RM_URL_STRICT_DEPLOYMENT": "true"}):
            with self.assertRaises(ValueError):
                public_base(env)

    def test_overlay_preserves_contract_and_rejects_overwrite(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "source"
            output = root / "output"
            source.mkdir()
            contract = {"openapi": "3.1.0", "paths": {"/api/v1/health": {"get": {}}}}
            file = source / "rm.openapi.json"
            original = json.dumps(contract)
            file.write_text(original)
            self.assertEqual(1, render(source, output, {
                "RM_HOSTNAME": "rm.example.kz", "RM_URL_SCHEME": "https", "RM_URL_PORT": "443"}))
            self.assertEqual(original, file.read_text())
            deployed = json.loads((output / file.name).read_text())
            self.assertEqual([{"url": "https://rm.example.kz"}], deployed.pop("servers"))
            self.assertEqual(contract, deployed)
            with self.assertRaises(ValueError):
                render(source, output, {})
            with self.assertRaises(ValueError):
                render(source, source / "child", {})

    def test_override_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "source"
            source.mkdir()
            (source / "rm.openapi.json").write_text(json.dumps({
                "openapi": "3.1.0", "paths": {"/api/v1/health": {
                    "get": {"servers": [{"url": "https://other.test"}]}}}}))
            with self.assertRaises(ValueError):
                render(source, root / "out", {})
            self.assertFalse((root / "out").exists())


if __name__ == "__main__":
    unittest.main()

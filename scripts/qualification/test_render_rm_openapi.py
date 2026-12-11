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

    def test_canonical_hostname_and_native_origin(self):
        env = {"RM_HOSTNAME": "RM.Example.KZ", "RM_URL_SCHEME": "https",
               "RM_URL_PORT": "443", "RM_CONTEXT_PATH": "/rm",
               "RM_SECURITY_NATIVE_QUALIFICATION_ENABLED": "true"}
        self.assertEqual("https://rm.example.kz/rm", public_base(env))
        self.assertEqual("https://rm.example.kz/rm", public_base({
            **env, "RM_SECURITY_NATIVE_ORIGIN": "https://rm.example.kz"}))
        for other in ({"RM_SECURITY_NATIVE_ORIGIN": "https://other.example.kz"},
                      {"RM_URL_SCHEME": "http"}):
            with self.assertRaises(ValueError):
                public_base({**env, **other})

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

    def test_all_reviewed_contracts_keep_paths_and_schemas(self):
        source = Path(__file__).resolve().parents[2] / "docs" / "api"
        files = sorted(source.glob("*.openapi.json"))
        self.assertTrue(files)
        before = {p.name: p.read_bytes() for p in files}
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / "deployed"
            env = {"RM_HOSTNAME": "rm.example.kz", "RM_URL_SCHEME": "https",
                   "RM_URL_PORT": "8443", "RM_CONTEXT_PATH": "/rm"}
            self.assertEqual(len(files), render(source, output, env))
            for p in files:
                self.assertEqual(before[p.name], p.read_bytes())
                expected = json.loads(before[p.name])
                expected["servers"] = [{"url": "https://rm.example.kz:8443/rm"}]
                self.assertEqual(expected, json.loads((output / p.name).read_text()))

    def test_complete_inventory_and_explicit_openapi_debt(self):
        root = Path(__file__).resolve().parents[2]
        contracts = root / "src/test/resources/contracts"
        native = [line.rsplit(" ", 1)[0] for line in
                  (contracts / "native-v1.routes").read_text().splitlines()]
        non_native = (contracts / "non-native-v1.routes").read_text().splitlines()
        universe = set(native + non_native)
        self.assertEqual(len(native) + len(non_native), len(universe))
        seen = set()
        operation_ids = set()
        for path in sorted((root / "docs/api").glob("*.openapi.json")):
            data = json.loads(path.read_text())
            def verify_refs(node):
                if isinstance(node, dict):
                    ref = node.get("$ref")
                    if isinstance(ref, str) and ref.startswith("#/"):
                        target = data
                        for part in ref[2:].split("/"):
                            target = target[part.replace("~1", "/").replace("~0", "~")]
                    for child in node.values():
                        verify_refs(child)
                elif isinstance(node, list):
                    for child in node:
                        verify_refs(child)
            verify_refs(data)
            for route, item in data["paths"].items():
                for verb in ("get", "post", "put", "delete", "patch", "head", "options", "trace"):
                    if verb not in item:
                        continue
                    op = verb.upper() + " " + route
                    self.assertIn(op, universe)
                    self.assertNotIn(op, seen)
                    seen.add(op)
                    operation = item[verb]
                    operation_id = operation["operationId"]
                    self.assertNotIn(operation_id, operation_ids)
                    operation_ids.add(operation_id)
                    self.assertTrue(any(code.startswith("2") for code in operation["responses"]), op)
        pending = (contracts / "openapi-v1.pending.routes").read_text().splitlines()
        self.assertEqual(len(pending), len(set(pending)))
        self.assertEqual(set(pending), universe - seen,
                         "Missing OpenAPI operations must be reconciled explicitly; no silent coverage drift")
        # No uncovered static method/path may be admitted, even through a changed debt registry.
        self.assertEqual([], pending, "All declared operations require static OpenAPI coverage")
        print(f"RM OpenAPI static coverage {len(seen)}/{len(universe)}; pending {len(pending)}")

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

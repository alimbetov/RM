import json
import tempfile
import unittest
from pathlib import Path
from probe_rm_hostname_migration import check, parse_base


class HostnameMigrationProbeTest(unittest.TestCase):
    def test_positive_and_negative_contracts(self):
        base = "https://new.example.test:8443/rm"
        old = "https://old.example.test:8443"
        calls = []

        def request(path, headers):
            calls.append((path, headers))
            if path.endswith("/health"):
                return 200, [("X-RM-Public-Base", base), ("X-RM-Api-Base", base + "/api/v1"),
                             ("Cache-Control", "no-store")], b'{"status":"UP","application":"RM"}'
            if headers["Origin"] == old:
                return 403, [], b'{}'
            return 200, [("Set-Cookie", "__Host-rm-csrf=fixture; Secure; Path=/; SameSite=Strict")], b'{"headerName":"X-RM-CSRF","token":"fixture"}'

        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)
            file = path / "fixture.openapi.json"
            file.write_text(json.dumps({"servers": [{"url": base}], "paths": {"/api/v1/health": {}}}))
            self.assertEqual("PASS", check(base, old, request, path)["nativePreviousOriginDenied"])
            self.assertEqual(3, len(calls))
            self.assertTrue(all("Authorization" not in headers and "Cookie" not in headers for _, headers in calls))
            file.write_text(json.dumps({"servers": [{"url": old}], "paths": {"/api/v1/health": {}}}))
            with self.assertRaises(AssertionError):
                check(base, old, request, path)

    def test_invalid_base(self):
        for value in ("http://host.test", "https://user@host.test", "https://host.test:443",
                      "https://host.test/rm/", "https://host.test/api/v1",
                      "https://host.test/../rm", "https://host.test?query=x"):
            with self.assertRaises(ValueError):
                parse_base(value)


if __name__ == "__main__":
    unittest.main()

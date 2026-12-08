import tempfile
import unittest
from pathlib import Path
from audit_rm_public_urls import scan, inspect, newly_rejected, public_findings


class AuditPublicUrlsTest(unittest.TestCase):
    def test_reject_api_and_request_derived_origin_but_review_external(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package = root / "kz/rm/sales"
            package.mkdir(parents=True)
            (package / "Example.java").write_text(
                'String a = "https://example.test/api/v1/orders";\n'
                'String b = "https://external.test/oauth";\n'
                'var c = ServletUriComponentsBuilder.fromCurrentRequest();\n'
                'var d = UriComponentsBuilder.newInstance();\n')
            resolver = root / "kz/rm/url"
            resolver.mkdir()
            (resolver / "PublicUrlResolver.java").write_text(
                'String a = "https://example.test/api/v1/orders";\n')
            findings = scan(root)
            self.assertEqual(["ABSOLUTE_API", "HTTP_LITERAL", "REQUEST_DERIVED_BASE", "URI_BUILDER"],
                             [f["rule"] for f in findings])
            self.assertEqual(2, sum(f["status"] == "REJECT" for f in findings))
            self.assertNotIn("example.test", str(findings))

    def test_fixed_baseline_rejects_changed_and_duplicate_violations(self):
        file = "kz/rm/sales/Example.java"
        old = 'String a = "https://old.test/api/v1/orders";'
        base = inspect(file, old)
        self.assertEqual([], newly_rejected(inspect(file, "\n"+old), base))
        self.assertEqual(1, len(newly_rejected(inspect(file, old+"\n"+old), base)))
        changed = inspect(file, old.replace("old.test", "new.test"))
        self.assertEqual(1, len(newly_rejected(changed, base)))
        self.assertEqual([], newly_rejected([], base))
        self.assertNotIn("_fingerprint", public_findings(changed)[0])
        self.assertNotIn("new.test", str(public_findings(changed)))

    def test_independent_test_fixtures_are_inventory_not_production_rejects(self):
        findings = inspect("Fixture.java", 'String a = "https://wrong.test/api/v1/health";', test=True)
        self.assertEqual("TEST_REVIEW", findings[0]["status"])
        self.assertEqual([], newly_rejected(findings, []))

    def test_request_address_is_reviewed(self):
        findings = inspect("Example.java", 'request.getServerName();\nrequest.getHeader("X-Forwarded-Host");')
        self.assertEqual(["REQUEST_ADDRESS", "REQUEST_ADDRESS"], [f["rule"] for f in findings])
        self.assertTrue(all(f["status"] == "REVIEW" for f in findings))


if __name__ == "__main__":
    unittest.main()

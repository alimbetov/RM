import tempfile
import unittest
from pathlib import Path
from audit_rm_public_urls import scan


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


if __name__ == "__main__":
    unittest.main()

import json
import hashlib
import tempfile
import unittest
from pathlib import Path
from probe_rm_hostname_migration import check, check_persisted_media, parse_base, check_oidc_tls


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

    def test_persisted_media_requires_canonical_links_and_exact_bytes(self):
        base = "https://new.example.test:8443/rm"
        image_bytes = b"synthetic image"
        fixture = {"sha": "a"*40, "offerRef": "B"*32, "imageRef": "C"*32,
                   "revokedRef": "D"*32, "imageSha256": hashlib.sha256(image_bytes).hexdigest(),
                   "imageSize": len(image_bytes), "tenantId": "12345678-1234-4321-8123-123456789abc",
                   "fileId": "12345678-1234-4321-8123-123456789def"}
        offer = "/api/v1/public/storefront/offers/" + fixture["offerRef"]
        image = "/api/v1/public/storefront/images/" + fixture["imageRef"]
        def request(path, headers):
            if path == offer:
                return 200, [("Cache-Control", "no-store"),
                    ("Link", f'<{base}{offer}>; rel="canonical"'),
                    ("Link", f'<{base}{image}>; rel="preview"')], json.dumps({
                    "publicRef": fixture["offerRef"], "images": [{"publicRef": fixture["imageRef"]}]}).encode()
            if path == image:
                return 200, [("Cache-Control", "no-store"), ("Content-Type", "image/png"),
                    ("X-Content-Type-Options", "nosniff")], image_bytes
            if path.endswith(fixture["revokedRef"]):
                return 404, [], b""
            return 401, [], b""
        self.assertEqual("PASS", check_persisted_media(base, request, fixture, "a"*40)["persistedImageDigest"])
        with self.assertRaises(AssertionError):
            check_persisted_media(base, request, fixture, "b"*40)
        with self.assertRaises(AssertionError):
            check_persisted_media(base, request, {**fixture, "imageSha256": "0"*64}, "a"*40)
        with self.assertRaises(AssertionError):
            check_persisted_media("https://wrong.example.test", request, fixture, "a"*40)

    def test_oidc_positive_and_revoked_access_are_mandatory(self):
        import uuid
        fixture = {key: str(uuid.uuid4()) for key in ("tenant", "foreignTenant", "role", "attachment", "order", "file")}
        pdf = b"test data"
        fixture.update({"buyer":"buyer.a.b","staff":"staff.a.b","size":len(pdf),
                        "digest":hashlib.sha256(pdf).hexdigest(),
                        "invalid":{key:key+".a.b" for key in ("issuer","audience","expired","idToken","signature")}})
        state = {"grant":True}
        def change(method, path):
            state["grant"] = method == "PUT"
        def storage(tenant,file):
            return f'AVAILABLE|CLEAN|{fixture["digest"]}|{len(pdf)}|RUSTFS|ACTIVE'
        def request(path, headers):
            token = headers.get("Authorization")
            if token not in ("Bearer buyer.a.b","Bearer staff.a.b") or path.startswith("/api/v1/buyer/") or path.startswith("/api/v1/tenants/"):
                return 401, [], b""
            if path.startswith("/api/v1/commercial/buyer/orders"):
                content = [{"orderId":fixture["order"],"status":"PLACED","tenantId":fixture["tenant"]}] if token == "Bearer buyer.a.b" and "page=0" in path else []
                return 200, [], json.dumps({"content":content}).encode()
            if token != "Bearer staff.a.b" or fixture["foreignTenant"] in path or not state["grant"]:
                return 403, [], b""
            return 200, [("Content-Type","application/octet-stream"),("Content-Disposition","attachment"),
                         ("Cache-Control","no-store"),("X-Content-Type-Options","nosniff")], pdf
        base = "https://rm.example.test:8443/rm"
        admin = {"Cookie":"session=fixture"}
        result = check_oidc_tls(base,request,fixture,admin,change,storage)
        self.assertEqual(["rmBinaryDownloadAttachment","rmOidcBuyerOrderHistory"],result["oidcTlsPositiveOperations"])
        self.assertTrue(state["grant"])
        with self.assertRaises(AssertionError):
            check_oidc_tls(base,request,{**fixture,"digest":"0"*64},admin,change,storage)
        with self.assertRaises(AssertionError):
            check_oidc_tls(base,request,fixture,admin,lambda method,path: None,storage)

    def test_invalid_base(self):
        for value in ("http://host.test", "https://user@host.test", "https://host.test:443",
                      "https://host.test/rm/", "https://host.test/api/v1",
                      "https://host.test/../rm", "https://host.test?query=x"):
            with self.assertRaises(ValueError):
                parse_base(value)


if __name__ == "__main__":
    unittest.main()

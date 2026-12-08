#!/usr/bin/env python3
"""HTTPS ingress probe; authenticated mode restricted to disposable loopback CI."""
import argparse
import os
import subprocess
import uuid
import hashlib
import re
import http.client
import json
import socket
import ssl
from http.cookies import SimpleCookie
from pathlib import Path
from urllib.parse import urlsplit


def parse_base(value):
    p = urlsplit(value)
    if (p.scheme != "https" or not p.hostname or p.username or p.password
            or p.query or p.fragment or p.path.endswith("/") or p.path.endswith("/api/v1")):
        raise ValueError("Expected HTTPS public base without trailing slash or API prefix")
    if p.path and any(not part or not all(c.isascii() and (c.isalnum() or c in "_-")
                        for c in part) for part in p.path[1:].split("/")):
        raise ValueError("Invalid external context prefix")
    if p.netloc != p.netloc.lower():
        raise ValueError("Use canonical lowercase authority")
    if p.port == 443:
        raise ValueError("Omit standard HTTPS port")
    return p


class DirectTLS(http.client.HTTPSConnection):
    def __init__(self, host, port, context, connect_ip=None):
        super().__init__(host, port, timeout=10, context=context)
        self.connect_ip = connect_ip

    def connect(self):
        if not self.connect_ip:
            return super().connect()
        raw = socket.create_connection((self.connect_ip, self.port), self.timeout)
        try:
            self.sock = self._context.wrap_socket(raw, server_hostname=self.host)
        except BaseException:
            raw.close()
            raise


def requester(base, context, connect_ip=None):
    parsed = parse_base(base)

    def request(path, headers, method='GET', body=None):
        conn = DirectTLS(parsed.hostname, parsed.port or 443, context, connect_ip)
        try:
            conn.request(method, parsed.path + path, body=body, headers=headers)
            response = conn.getresponse()
            body = response.read(65537)
            if len(body) > 65536:
                raise ValueError("Unexpected oversized qualification response")
            return response.status, response.getheaders(), body
        finally:
            conn.close()

    return request


def header_values(headers, name):
    return [value for key, value in headers if key.lower() == name.lower()]


def require(condition, label):
    if not condition:
        raise AssertionError(label)


def one(headers, name, expected):
    require(header_values(headers, name) == [expected], "Unexpected " + name)


def check(base, previous_origin, request, contracts):
    parsed = parse_base(base)
    origin = "https://" + parsed.netloc
    prev = parse_base(previous_origin)
    require(not prev.path and previous_origin != origin, "Previous origin must be distinct and pathless")
    hostile = {"X-Forwarded-Host": "untrusted.invalid", "X-Forwarded-Proto": "http",
               "X-Forwarded-Port": "80", "X-Forwarded-Prefix": "/unexpected",
               "Forwarded": "host=untrusted.invalid;proto=http"}
    status, headers, body = request("/api/v1/health", hostile)
    require(status == 200, "Health status")
    require(json.loads(body) == {"status": "UP", "application": "RM"}, "Health body")
    one(headers, "X-RM-Public-Base", base)
    one(headers, "X-RM-Api-Base", base + "/api/v1")
    one(headers, "Cache-Control", "no-store")
    files = sorted(Path(contracts).glob("*.openapi.json"))
    require(bool(files), "No rendered OpenAPI contracts")
    for file in files:
        doc = json.loads(file.read_text(encoding="utf-8"))
        require(doc.get("servers") == [{"url": base}], "OpenAPI server mismatch: " + file.name)
        require(all(path.startswith("/api/v1/") for path in doc["paths"]), "API path mismatch")
    status, headers, body = request("/api/v1/iam/auth/csrf", {**hostile, "Origin": origin})
    require(status == 200, "Current native origin denied")
    require(json.loads(body).get("headerName") == "X-RM-CSRF", "CSRF response contract")
    cookie = SimpleCookie()
    for raw in header_values(headers, "Set-Cookie"):
        cookie.load(raw)
    csrf = cookie.get("__Host-rm-csrf")
    require(csrf is not None and bool(csrf["secure"]) and csrf["path"] == "/"
            and not csrf["domain"] and csrf["samesite"].lower() == "strict", "CSRF cookie scope")
    status, headers, _ = request("/api/v1/iam/auth/csrf", {**hostile, "Origin": previous_origin})
    require(status == 403, "Previous origin was not rejected")
    require(not header_values(headers, "Set-Cookie"), "Rejected origin received a cookie")
    return {"health": "PASS", "openapiContracts": len(files), "nativeCurrentOrigin": "PASS",
            "nativePreviousOriginDenied": "PASS", "csrfCookieScope": "PASS"}


def check_persisted_media(base, request, fixture, sha):
    """Verify identical publication and bytes across actual process restarts.
    No credentials, storage addresses or source identifiers are emitted in evidence."""
    require(re.fullmatch(r"[0-9a-f]{40}", sha or "") is not None, "Invalid evidence SHA")
    require(fixture.get("sha") == sha, "Fixture SHA mismatch")
    for key in ("offerRef", "imageRef", "revokedRef"):
        require(re.fullmatch(r"[A-Za-z0-9_-]{32}", fixture[key]) is not None, "Invalid reference")
    for key in ("tenantId", "fileId"):
        require(re.fullmatch(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", fixture[key]) is not None,
                "Invalid private identifier")
    require(re.fullmatch(r"[0-9a-f]{64}", fixture["imageSha256"]) is not None, "Invalid digest")
    require(type(fixture["imageSize"]) is int and 0 < fixture["imageSize"] <= 65536, "Invalid fixture size")
    require(fixture["imageRef"] != fixture["revokedRef"], "Invalid publication fixture")
    offer = "/api/v1/public/storefront/offers/" + fixture["offerRef"]
    image = "/api/v1/public/storefront/images/" + fixture["imageRef"]
    status, headers, body = request(offer, {"X-Forwarded-Host": "untrusted.invalid"})
    require(status == 200, "Persisted offer unavailable")
    card = json.loads(body)
    require(card.get("publicRef") == fixture["offerRef"], "Offer identity changed")
    require([x["publicRef"] for x in card["images"]] == [fixture["imageRef"]], "Image identity changed")
    one(headers, "Cache-Control", "no-store")
    require(set(header_values(headers, "Link")) ==
            {f'<{base}{offer}>; rel="canonical"', f'<{base}{image}>; rel="preview"'},
            "Canonical or preview link mismatch")
    # Follow only a link matching the known canonical base and expected public operation.
    preview = next(v for v in header_values(headers, "Link") if v.endswith('; rel="preview"'))
    preview_path = preview[1:preview.index(">")][len(base):]
    status, headers, body = request(preview_path, {})
    require(status == 200, "Persisted image unavailable")
    one(headers, "Content-Type", "image/png")
    one(headers, "Cache-Control", "no-store")
    one(headers, "X-Content-Type-Options", "nosniff")
    require(len(body) == fixture["imageSize"], "Persisted image size changed")
    require(hashlib.sha256(body).hexdigest() == fixture["imageSha256"], "Persisted image digest changed")
    revoked = "/api/v1/public/storefront/images/" + fixture["revokedRef"]
    status, headers, _ = request(revoked, {})
    require(status == 404 and not header_values(headers, "Link"), "Revoked publication accessible")
    private = ("/api/v1/tenants/" + fixture["tenantId"] + "/files/media/"
               + fixture["fileId"] + "/content?scope=OWN_UPLOADS")
    status, headers, _ = request(private, {})
    require(status == 401 and not header_values(headers, "Link"), "Anonymous private content admitted")
    return {"persistedOffer": "PASS", "persistedImageDigest": "PASS",
            "revokedPublicationDenied": "PASS", "privateFileDenied": "PASS"}



def native_lifecycle(base, request, credentials, state_path, phase):
    origin = "https://" + parse_base(base).netloc
    def cookie(headers, name, http_only=False):
        jar = SimpleCookie()
        for value in header_values(headers, "Set-Cookie"):
            jar.load(value)
        item = jar.get(name)
        require(item is not None and item["secure"] and item["path"] == "/"
                and not item["domain"] and item["samesite"].lower() == "strict"
                and (not http_only or item["httponly"]), "Cookie contract")
        require(bool(item.value), "Empty cookie")
        return item.value

    def login(kind):
        status, headers, _ = request("/api/v1/iam/auth/csrf", {"Origin": origin})
        require(status == 200, "Login CSRF")
        csrf = cookie(headers, "__Host-rm-csrf")
        status, headers, _ = request("/api/v1/iam/auth/login", {
            "Origin": origin, "Cookie": "__Host-rm-csrf=" + csrf,
            "X-RM-CSRF": csrf, "Content-Type": "application/json"}, "POST",
            json.dumps({"email": credentials[kind+"Email"],
                        "password": credentials[kind+"Password"]}).encode())
        require(status == 204, "Native login")
        session = cookie(headers, "__Host-rm-session", True)
        status, headers, _ = request("/api/v1/iam/auth/csrf", {
            "Origin": origin, "Cookie": "__Host-rm-session=" + session})
        require(status == 200, "Session CSRF")
        csrf = cookie(headers, "__Host-rm-csrf")
        return {"Origin": origin, "Cookie": "__Host-rm-session=" + session
                + "; __Host-rm-csrf=" + csrf, "X-RM-CSRF": csrf}

    def call(method, path, auth, expected, payload=None, binary=None):
        headers = dict(auth)
        body = None
        if payload is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(payload).encode()
        if binary is not None:
            headers["Content-Type"] = "application/octet-stream"
            body = binary
        status, headers, result = request(path, headers, method, body)
        require(status == expected, "Native operation status: " + method + " expected " + str(expected) + " got " + str(status))
        if expected in (401, 403):
            require(not header_values(headers, "Link"), "Denied operation leaked link")
        return headers, result

    def logout(auth):
        call("POST", "/api/v1/iam/auth/logout", auth, 204)
        call("GET", "/api/v1/iam/me/tenants", auth, 401)

    def storage_snapshot(tenant, file_id):
        tenant, file_id = str(uuid.UUID(tenant)), str(uuid.UUID(file_id))
        sql = ("SELECT f.state,f.scan_status,f.sha256,f.size_bytes,s.provider,s.state "
               "FROM crm.file_object f JOIN crm.file_storage s "
               "ON s.tenant_id=f.tenant_id AND s.file_id=f.id "
               "WHERE f.tenant_id='"+tenant+"' AND f.id='"+file_id+"' AND s.state='ACTIVE'")
        result = subprocess.run(["psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1",
            "-h", "127.0.0.1", "-U", "rm", "-d", "rm_test", "-c", sql],
            env={**os.environ, "PGPASSWORD": "rm_ci_only"}, capture_output=True,
            text=True, timeout=10, check=True)
        return result.stdout.strip()

    def management_lifecycle(root, role, user, prior_rule):
        # Candidate admission only, real TLS + Native session + existing tenant RBAC.
        # No scheduler, worker minting, or synthetic canonical event injection.
        report = root+"/reports"
        policy = root+"/evt/policies"
        positive = []
        denied = []
        def read(path, expected=200, actor=owner):
            _, body = call("GET", path, actor, expected)
            return json.loads(body) if expected == 200 else None

        headers, body = call("GET", report+"/templates", owner, 200)
        require(any(row["reportCode"] == "RM-R02" and row["format"] == "XLSX"
                    for row in json.loads(body)), "Report template missing")
        one(headers, "Cache-Control", "no-store")
        positive.append("rmReportTemplates")
        require(read(report+"/jobs")["items"] == [], "Unexpected report jobs")
        positive.append("rmReportJobs")
        catalog = read(policy+"/catalog")
        require(any(row["kind"] == "ORDER_PLACED" and row["ruleSupported"] for row in catalog),
                "EVT source catalog missing")
        positive.append("rmEvtPolicyCatalog")
        previous = read(policy)["items"]
        if prior_rule is None:
            require(previous == [], "Unexpected policies")
        else:
            require(any(row["ruleId"] == prior_rule for row in previous), "Policy missing after restart")
            require(read(policy+"/"+prior_rule)["state"] == "PAUSED", "Persisted policy state")
            require(len(read(policy+"/"+prior_rule+"/history")["items"]) == 3, "Persisted policy history")

        draft = {"body": "TLS {{order.id}}", "recipients": [user], "eventKind": "ORDER_PLACED"}
        _, body = call("POST", policy, owner, 201, draft)
        created = json.loads(body)
        rule = str(uuid.UUID(created["ruleId"]))
        rule_path = policy+"/"+rule
        require(created["state"] == "DRAFT" and created["rowVersion"] == 0
                and created["currentRevision"] == 1, "EVT initial revision")
        positive.append("rmEvtPolicyCreate")
        require(read(rule_path)["currentRevision"] == 1, "EVT detail")
        positive.append("rmEvtPolicyGet")
        revision = {"expectedVersion": 0, "draft": draft}
        _, body = call("PUT", rule_path, owner, 200, revision)
        require(json.loads(body)["currentRevision"] == 2, "EVT revision")
        call("PUT", rule_path, owner, 409, revision)
        positive.append("rmEvtPolicyRevise")
        transition = {"expectedVersion": 1, "state": "PAUSED"}
        _, body = call("PUT", rule_path+"/state", owner, 200, transition)
        require(json.loads(body)["state"] == "PAUSED", "EVT state")
        positive.append("rmEvtPolicyTransition")
        require(len(read(rule_path+"/history")["items"]) == 3, "EVT lifecycle history")
        positive.append("rmEvtPolicyHistory")
        require(len(read(policy)["items"]) == len(previous)+1, "EVT list")
        positive.append("rmEvtPolicyList")

        # Full 13-operation negative matrix with a valid foreign Native session.
        # The four operations lacking positive runtime fixtures are NOT marked PASS.
        missing_job = report+"/jobs/"+str(uuid.uuid4())
        request_body = {"reportCode": "RM-R02", "calendarVersion": 1,
                        "lastClosedMonth": "2025-01-01", "requestKey": "tls_"+uuid.uuid4().hex}
        preview = {"revision": 2, "eventId": str(uuid.uuid4()), "recipientId": user}
        routes = [
            ("rmReportTemplates", "GET", report+"/templates", None),
            ("rmReportJobs", "GET", report+"/jobs", None),
            ("rmReportJobRegister", "POST", report+"/jobs", request_body),
            ("rmReportJobDetail", "GET", missing_job, None),
            ("rmReportJobRetry", "POST", missing_job+"/retry", None),
            ("rmEvtPolicyCatalog", "GET", policy+"/catalog", None),
            ("rmEvtPolicyList", "GET", policy, None),
            ("rmEvtPolicyCreate", "POST", policy, draft),
            ("rmEvtPolicyGet", "GET", rule_path, None),
            ("rmEvtPolicyRevise", "PUT", rule_path, {"expectedVersion": 2, "draft": draft}),
            ("rmEvtPolicyHistory", "GET", rule_path+"/history", None),
            ("rmEvtPolicyTransition", "PUT", rule_path+"/state", {"expectedVersion": 2, "state": "ARCHIVED"}),
            ("rmEvtPolicyPreview", "POST", rule_path+"/preview", preview),
        ]
        for operation, method, path, payload in routes:
            call(method, path, outsider, 403, payload)
            foreign = "/api/v1/tenants/"+str(uuid.uuid4())+path[len(root):]
            call(method, foreign, owner, 403, payload)
            if method == "GET":
                call(method, path, {}, 401)
            else:
                # No token and explicitly foreign Origin are independent failures.
                no_csrf = {key: value for key, value in owner.items() if key != "X-RM-CSRF"}
                call(method, path, no_csrf, 403, payload)
                call(method, path, {**owner, "Origin": "https://foreign.example.test"}, 403, payload)
            denied.append(operation)
        call("POST", report+"/jobs", owner, 400, {})
        call("GET", missing_job, owner, 403)
        call("POST", missing_job+"/retry", owner, 403)
        call("GET", policy+"?limit=101", owner, 400)
        call("GET", report+"/jobs?limit=101", owner, 400)
        # Permission removal must be visible within the already authenticated session.
        for permission, endpoints in (
                ("EVT_POLICY_MANAGE", (policy, policy+"/catalog", rule_path, rule_path+"/history")),
                ("REPORT_GENERATE", (report+"/jobs", report+"/templates"))):
            grant = root+"/iam/roles/"+role+"/permissions/"+permission
            call("DELETE", grant, owner, 204)
            for endpoint in endpoints:
                call("GET", endpoint, owner, 403)
            call("PUT", grant, owner, 204)
            for endpoint in endpoints:
                call("GET", endpoint, owner, 200)
        require(read(rule_path)["state"] == "PAUSED" and len(read(rule_path+"/history")["items"]) == 3,
                "Denied policy operation mutated state")
        require(read(report+"/jobs")["items"] == [], "Denied report operation created a job")
        require(len(read(policy)["items"]) == len(previous)+1, "Denied policy operation created a rule")
        return rule, {"managementTlsDiscovery": "PASS", "managementTlsSecurity": "PASS",
                      "managementTlsPositiveOperations": sorted(positive),
                      "managementTlsDeniedOperations": sorted(denied),
                      "managementTlsRevocation": "PASS",
                      "managementTlsPersistedPolicy": "PASS" if prior_rule is not None else "SEEDED"}

    owner = login("owner")
    outsider = login("outsider")
    pdf = b"%PDF-1.4\n1 0 obj\n<< >>\nendobj\n%%EOF\n"
    digest = hashlib.sha256(pdf).hexdigest()
    if phase == "old":
        tenant = str(uuid.uuid4())
        _, onboarded = call("POST", "/api/v1/iam/me/tenants", owner, 200, {
            "tenantId": tenant, "legalName": "TLS Files LLP", "displayName": "TLS Files",
            "countryCode": "KZ", "additional": False})
        user = str(uuid.UUID(json.loads(onboarded)["ownerUserId"]))
        prior_rule = None
        root = "/api/v1/tenants/" + tenant
        _, body = call("POST", root+"/iam/roles", owner, 200,
                       {"code": "TLS_FILES", "displayName": "TLS Files"})
        role = str(uuid.UUID(json.loads(body)["id"]))
        for permission in ("FILES_UPLOAD", "FILES_READ", "FILES_ATTACH", "REPORT_GENERATE",
                           "SALES_ORDER_READ", "EVT_POLICY_MANAGE", "EVT_PREVIEW"):
            call("PUT", root+"/iam/roles/"+role+"/permissions/"+permission, owner, 204)
        call("PUT", root+"/iam/roles/"+role+"/own-working-role", owner, 204)
        intent = {"mimeType": "application/pdf", "declaredSizeBytes": len(pdf),
                  "requestKey": "tls_"+uuid.uuid4().hex}
        headers, body = call("POST", root+"/files/upload-intents", owner, 200, intent)
        doc = json.loads(body)
        file_id = str(uuid.UUID(doc["fileId"]))
        require(doc["state"] == "STAGED", "Upload not staged")
        upload = root+"/files/upload-intents/"+file_id+"/content"
        one(headers, "Link", f'<{base}{upload}>; rel="edit-media"')
        headers, body = call("GET", root+"/files/upload-intents/"+file_id, owner, 200)
        require(json.loads(body)["scanStatus"] == "NOT_SCANNED", "Staged scan state")
        one(headers, "Link", f'<{base}{upload}>; rel="edit-media"')
        for _ in range(2):
            _, body = call("PUT", upload, owner, 200, binary=pdf)
            doc = json.loads(body)
            require(doc["fileId"] == file_id and doc["state"] == "AVAILABLE"
                    and doc["scanStatus"] == "CLEAN", "Real upload state")
        changed = bytearray(pdf)
        changed[10] ^= 1
        call("PUT", upload, owner, 400, binary=bytes(changed))
    else:
        saved = json.loads(state_path.read_text())
        tenant, role, file_id, user, prior_rule = (str(uuid.UUID(saved[k])) for k in
                                                  ("tenant", "role", "file", "user", "rule"))
        root = "/api/v1/tenants/" + tenant
    rule, management = management_lifecycle(root, role, user, prior_rule)
    if phase == "old":
        state_path.write_text(json.dumps({"tenant": tenant, "role": role, "file": file_id,
                                          "user": user, "rule": rule}))
    expected = f"AVAILABLE|CLEAN|{digest}|{len(pdf)}|RUSTFS|ACTIVE"
    require(storage_snapshot(tenant, file_id) == expected, "Storage metadata mismatch")
    download = root+"/files/media/"+file_id+"/content?scope=OWN_UPLOADS"
    headers, body = call("GET", download, owner, 200)
    require(body == pdf, "Authenticated byte mismatch")
    one(headers, "Content-Type", "application/octet-stream")
    one(headers, "Cache-Control", "no-store")
    one(headers, "X-Content-Type-Options", "nosniff")
    call("GET", download, {}, 401)
    call("GET", download, outsider, 403)
    if phase == "new":
        call("DELETE", root+"/iam/roles/"+role+"/permissions/FILES_READ", owner, 204)
        call("GET", download, owner, 403)
        call("PUT", root+"/iam/roles/"+role+"/permissions/FILES_READ", owner, 204)
        _, body = call("GET", download, owner, 200)
        require(body == pdf, "Restored access byte mismatch")
    require(storage_snapshot(tenant, file_id) == expected, "Denied/replay storage mutation")
    logout(outsider)
    logout(owner)
    result = {"nativeTlsLogin": "PASS", "nativePrivateDownload": "PASS",
              "nativeForeignDenied": "PASS", "nativeLogoutDenied": "PASS",
              "nativeRustFsMetadata": "PASS"}
    result["nativeUploadReplay" if phase == "old" else "nativeReadRevocation"] = "PASS"
    result.update(management)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True)
    parser.add_argument("--previous-origin", required=True)
    parser.add_argument("--contracts", type=Path, required=True)
    parser.add_argument("--fixture", type=Path)
    parser.add_argument("--sha")
    parser.add_argument("--native-credentials", type=Path)
    parser.add_argument("--native-state", type=Path)
    parser.add_argument("--native-phase", choices=("old", "new"))
    parser.add_argument("--ca-file", help="Optional private test CA; TLS hostname verification stays enabled")
    parser.add_argument("--connect-ip", help="Optional loopback TLS fixture address; preserves SNI and Host")
    args = parser.parse_args()
    if args.connect_ip and args.connect_ip not in ("127.0.0.1", "::1"):
        parser.error("Explicit connection override is restricted to loopback")
    if bool(args.fixture) != bool(args.sha):
        parser.error("--fixture and --sha must be supplied together")
    native_args = (args.native_credentials, args.native_state, args.native_phase)
    if any(native_args) and not (all(native_args) and args.fixture and args.ca_file
            and args.connect_ip == "127.0.0.1" and os.environ.get("GITHUB_ACTIONS") == "true"):
        parser.error("Authenticated probe requires disposable loopback CI")
    context = ssl.create_default_context(cafile=args.ca_file)
    try:
        request = requester(args.base, context, args.connect_ip)
        result = check(args.base, args.previous_origin, request, args.contracts)
        if args.fixture:
            result.update(check_persisted_media(args.base, request,
                json.loads(args.fixture.read_text(encoding="utf-8")), args.sha))
        if args.native_credentials:
            require(args.native_credentials.stat().st_mode & 0o077 == 0, "Credential permissions")
            result.update(native_lifecycle(args.base, request,
                json.loads(args.native_credentials.read_text()), args.native_state, args.native_phase))
    except (ValueError, AssertionError, OSError, http.client.HTTPException, KeyError, TypeError,
            subprocess.SubprocessError):
        # Do not print exception details, response bodies, cookie values or capability URLs.
        print(json.dumps({"qualification": "FAIL"}))
        return 1
    print(json.dumps({"qualification": "PASS", "publicBase": args.base,
                      "previousOrigin": args.previous_origin, **result}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env python3
"""Read-only HTTPS ingress probe. Never send credentials, follow redirects or log tokens."""
import argparse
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

    def request(path, headers):
        conn = DirectTLS(parsed.hostname, parsed.port or 443, context, connect_ip)
        try:
            conn.request("GET", parsed.path + path, headers=headers)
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True)
    parser.add_argument("--previous-origin", required=True)
    parser.add_argument("--contracts", type=Path, required=True)
    parser.add_argument("--ca-file", help="Optional private test CA; TLS hostname verification stays enabled")
    parser.add_argument("--connect-ip", help="Optional loopback TLS fixture address; preserves SNI and Host")
    args = parser.parse_args()
    if args.connect_ip and args.connect_ip not in ("127.0.0.1", "::1"):
        parser.error("Explicit connection override is restricted to loopback")
    context = ssl.create_default_context(cafile=args.ca_file)
    try:
        result = check(args.base, args.previous_origin,
                       requester(args.base, context, args.connect_ip), args.contracts)
    except (ValueError, AssertionError, OSError, http.client.HTTPException, KeyError, TypeError):
        # Do not print exception details, response bodies, cookie values or capability URLs.
        print(json.dumps({"qualification": "FAIL"}))
        return 1
    print(json.dumps({"qualification": "PASS", **result}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

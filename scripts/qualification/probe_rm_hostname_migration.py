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



def check_oidc_tls(base, request, fixture, native_admin, change_grant, storage_snapshot):
    """Actual bearer operations only; never return tokens, identifiers or raw bodies."""
    tenant, foreign, attachment, order, file_id, role = (
        str(uuid.UUID(fixture[key])) for key in ("tenant", "foreignTenant", "attachment", "order", "file", "role"))
    require(tenant != foreign, "OIDC tenant scope")
    require(re.fullmatch(r"[0-9a-f]{64}", fixture["digest"]) is not None, "OIDC fixture digest")
    require(type(fixture["size"]) is int and 0 < fixture["size"] <= 65536, "OIDC fixture size")
    require(set(fixture["invalid"]) == {"issuer", "audience", "expired", "idToken", "signature"}, "OIDC token matrix")
    history = "/api/v1/commercial/buyer/orders"
    binary = "/api/v1/binary/tenants/"+tenant+"/files/customer-attachments/"+attachment+"/content"
    foreign_binary = "/api/v1/binary/tenants/"+foreign+"/files/customer-attachments/"+attachment+"/content"
    origin = "https://"+parse_base(base).netloc
    def bearer(token):
        require(isinstance(token, str) and len(token.split(".")) == 3, "Signed token fixture")
        return {"Authorization": "Bearer "+token}
    def deny(path, headers, expected):
        status, response_headers, _ = request(path, headers)
        require(status == expected and not header_values(response_headers, "Link"), "OIDC denial contract")
    buyer, staff = bearer(fixture["buyer"]), bearer(fixture["staff"])
    status, headers, body = request(history+"?page=0&size=1", buyer)
    require(status == 200, "OIDC buyer history")
    page = json.loads(body)
    require(page["content"] == [{"orderId": order, "status": "PLACED", "tenantId": tenant}], "OIDC ownership")
    page_keys = sorted(page)
    require(set(page["content"][0])=={"orderId","status","tenantId"},"OIDC buyer receipt wire")
    status, _, body = request(history+"?page=1&size=1", buyer)
    require(status == 200 and json.loads(body)["content"] == [], "OIDC buyer pagination")
    status, _, body = request(history+"?page=0&size=1", staff)
    require(status == 200 and json.loads(body)["content"] == [], "OIDC foreign buyer history")
    expected_storage = f'AVAILABLE|CLEAN|{fixture["digest"]}|{fixture["size"]}|RUSTFS|ACTIVE'
    require(storage_snapshot(tenant, file_id) == expected_storage, "OIDC storage before")
    def download():
        status, headers, body = request(binary, staff)
        require(status == 200, "OIDC attachment download")
        one(headers, "Content-Type", "application/octet-stream")
        one(headers, "Content-Disposition", "attachment")
        one(headers, "Cache-Control", "no-store")
        one(headers, "X-Content-Type-Options", "nosniff")
        require(len(body) == fixture["size"] and hashlib.sha256(body).hexdigest() == fixture["digest"], "OIDC bytes")
    download()
    for path in (history, binary):
        deny(path, {}, 401)
        deny(path, native_admin, 401)
        for token in fixture["invalid"].values():
            deny(path, bearer(token), 401)
    deny(binary, buyer, 403)
    deny(foreign_binary, staff, 403)
    deny("/api/v1/buyer/orders", {**buyer, "Origin": origin}, 401)
    deny("/api/v1/tenants/"+tenant+"/files/customer-attachments/"+attachment+"/content", {**staff, "Origin": origin}, 401)
    grant = "/api/v1/tenants/"+tenant+"/iam/roles/"+role+"/permissions/FILES_READ"
    change_grant("DELETE", grant)
    deny(binary, staff, 403)
    change_grant("PUT", grant)
    download()
    require(storage_snapshot(tenant, file_id) == expected_storage, "OIDC storage after")
    return {"oidcTlsPositiveOperations": ["rmBinaryDownloadAttachment", "rmOidcBuyerOrderHistory"],
            "oidcTlsInvalidTokens": "PASS", "oidcTlsTransportSeparation": "PASS",
            "oidcTlsForeignDenied": "PASS", "oidcTlsRevocation": "PASS",
            "oidcTlsRustFsMetadata": "PASS", "oidcBuyerPageKeys": page_keys}


def check_oidc_extended(base, request, fixture, change_grant, storage_snapshot):
    """Four binary writes and two seller reads; the QR order is never fulfilled by the generic command."""
    import struct
    import zlib
    tenant, foreign, item, offer, order, role = (str(uuid.UUID(fixture[k])) for k in
        ("tenant","foreignTenant","item","offer","order","role"))
    require(re.fullmatch(r"[A-Za-z0-9_-]{32}", fixture["publicOffer"]) is not None, "Public offer reference")
    staff = {"Authorization": "Bearer "+fixture["staff"]}
    buyer = {"Authorization": "Bearer "+fixture["buyer"]}
    root = "/api/v1/binary/tenants/"+tenant
    seller = "/api/v1/commercial/seller/tenants/"+tenant+"/orders/"+order
    positive = []
    denied = []
    def call(method, path, actor, expected, payload=None, data=None):
        headers = dict(actor)
        if payload is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(payload).encode()
        elif data is not None:
            headers["Content-Type"] = "application/octet-stream"
        status, response_headers, body = request(path, headers, method, data)
        require(status == expected, "OIDC extended status")
        if expected >= 400:
            require(not header_values(response_headers, "Link"), "Denied navigation")
        return response_headers, body
    def deny_route(operation, method, path, payload=None, data=None):
        call(method,path,{},401,payload,data)
        call(method,path,buyer,403,payload,data)
        foreign_path=path.replace("/tenants/"+tenant+"/","/tenants/"+foreign+"/",1)
        require(foreign_path != path, "Foreign route scope")
        call(method,foreign_path,staff,403,payload,data)
        denied.append(operation)

    _, body = call("GET",seller,staff,200)
    detail = json.loads(body)
    require(detail["order"]["id"] == order and detail["order"]["status"] == "PLACED"
            and detail["order"]["currency"] == "KZT" and detail["order"]["totalAmount"] == 100, "Seller order snapshot")
    require(len(detail["lines"]) == 1 and detail["lines"][0]["offerId"] == offer
            and detail["lines"][0]["catalogItemId"] == item and detail["lines"][0]["quantity"] == 1
            and detail["lines"][0]["unitPriceSnapshot"] == 100, "Seller immutable line")
    require(set(detail["lines"][0])=={"id","offerId","catalogItemId","titleSnapshot","quantity","unitPriceSnapshot","currency"},"Seller line wire")
    require(set(detail) == {"order","lines"} and set(detail["order"]) ==
            {"id","status","totalAmount","currency","createdAt","rowVersion"}, "Seller privacy shape")
    positive.append("rmOidcSellerOrderDetail")
    deny_route("rmOidcSellerOrderDetail","GET",seller)
    absent=seller.rsplit("/",1)[0]+"/"+str(uuid.uuid4())
    _, missing=call("GET",absent,staff,404)
    require(json.loads(missing)=={"code":"RESOURCE_NOT_FOUND"},"Seller detail missing DTO")
    events = seller+"/events?page=0&size=20"
    _, body = call("GET",events,staff,200)
    history = json.loads(body)
    require(len(history) == 1 and history[0]["eventType"] == "PLACED", "Seller initial history")
    require(set(history[0]) == {"id","eventType","occurredAt"}, "Seller history shape")
    _, body = call("GET",seller+"/events?page=1&size=20",staff,200)
    require(json.loads(body) == [], "Seller history page")
    positive.append("rmOidcSellerStatusHistory")
    deny_route("rmOidcSellerStatusHistory","GET",events)
    _, missing=call("GET",absent+"/events",staff,404)
    require(json.loads(missing)=={"code":"RESOURCE_NOT_FOUND"},"Seller history missing DTO")
    _, invalid=call("GET",seller+"/events?page=-1&size=20",staff,400)
    require(json.loads(invalid)=={"code":"INVALID_REQUEST"},"Seller history invalid page DTO")
    grant = "/api/v1/tenants/"+tenant+"/iam/roles/"+role+"/permissions/SALES_ORDER_READ"
    change_grant("DELETE",grant)
    call("GET",seller,staff,403)
    call("GET",events,staff,403)
    change_grant("PUT",grant)
    _, body = call("GET",seller,staff,200)
    require(json.loads(body) == detail, "Seller unchanged after denial")

    # Deterministic 2x2 RGB PNG, with a fresh request key for each hostname.
    def chunk(kind, data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data)&0xffffffff)
    png = b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",2,2,8,2,0,0,0))
    png += chunk(b"IDAT",zlib.compress(b"\x00\xff\x00\x00\x00\xff\x00\x00\x00\x00\xff\xff\xff\xff"))+chunk(b"IEND",b"")
    begin = root+"/files/upload-intents"
    intent = {"mimeType":"image/png","declaredSizeBytes":len(png),"requestKey":"oidc_tls_"+uuid.uuid4().hex}
    headers, body = call("POST",begin,staff,200,intent)
    doc = json.loads(body)
    source = str(uuid.UUID(doc["fileId"]))
    require(set(doc)=={"fileId","state","scanStatus","mimeType","declaredSizeBytes"}
            and doc["mimeType"]=="image/png" and doc["declaredSizeBytes"]==len(png)
            and doc["state"] == "STAGED" and doc["scanStatus"] == "NOT_SCANNED", "OIDC staged upload wire")
    upload = begin+"/"+source+"/content"
    one(headers,"Link",f'<{base}{upload}>; rel="edit-media"')
    _, body = call("POST",begin,staff,200,intent)
    require(json.loads(body)==doc,"OIDC intent replay")
    positive.append("rmBinaryBeginUpload")
    deny_route("rmBinaryBeginUpload","POST",begin,{**intent,"requestKey":"oidc_deny_"+uuid.uuid4().hex})
    # First invalid length must not leave an active claim or block the next valid upload.
    call("PUT",upload,staff,400,data=png[:-1])
    for _ in range(2):
        _, body = call("PUT",upload,staff,200,data=png)
        ready=json.loads(body)
        require(ready["fileId"]==source and ready["state"]=="AVAILABLE" and ready["scanStatus"]=="CLEAN","OIDC available upload")
    changed=bytearray(png);changed[-1]^=1
    call("PUT",upload,staff,400,data=bytes(changed))
    call("PUT",upload,staff,400,data=png[:-1])
    expected=f"AVAILABLE|CLEAN|{hashlib.sha256(png).hexdigest()}|{len(png)}|RUSTFS|ACTIVE"
    require(storage_snapshot(tenant,source)==expected,"OIDC immutable source")
    positive.append("rmBinaryUploadContent")
    deny_route("rmBinaryUploadContent","PUT",upload,data=png)
    publish=root+"/catalog/items/"+item+"/public-images"
    publication={"sourceFileId":source,"sortOrder":0,"requestKey":"oidc_img_"+uuid.uuid4().hex,"sellerApproved":True}
    _, body=call("POST",publish,staff,200,publication)
    image=json.loads(body)
    require(set(image)=={"publicRef","mimeType","width","height","sortOrder"},"OIDC public image wire")
    public_ref=image["publicRef"]
    require(re.fullmatch(r"[A-Za-z0-9_-]{32}",public_ref) is not None and image["mimeType"]=="image/png"
            and image["width"]==2 and image["height"]==2 and image["sortOrder"]==0,"OIDC publication")
    _, body=call("POST",publish,staff,200,publication)
    require(json.loads(body)==image,"OIDC publication replay")
    positive.append("rmBinaryPublishImage")
    deny_route("rmBinaryPublishImage","POST",publish,{**publication,"requestKey":"oidc_deny_"+uuid.uuid4().hex})
    public_path="/api/v1/public/storefront/images/"+public_ref
    offer_path="/api/v1/public/storefront/offers/"+fixture["publicOffer"]
    headers, body=call("GET",offer_path,{},200)
    require([x["publicRef"] for x in json.loads(body)["images"]]==[public_ref],"OIDC public image discovery")
    require(f'<{base}{public_path}>; rel="preview"' in header_values(headers,"Link"),"OIDC canonical preview")
    headers, data=call("GET",public_path,{},200)
    one(headers,"Content-Type","image/png")
    require(data.startswith(b"\x89PNG\r\n\x1a\n"),"OIDC derivative bytes")
    revoke=root+"/catalog/public-images/"+public_ref
    deny_route("rmBinaryRevokeImage","DELETE",revoke)
    for _ in range(2):
        call("DELETE",revoke,staff,204)
    positive.append("rmBinaryRevokeImage")
    call("GET",public_path,{},404)
    _, body=call("GET",offer_path,{},200)
    require(json.loads(body)["images"]==[],"OIDC revoked discovery")
    require(storage_snapshot(tenant,source)==expected,"OIDC source retained")
    _, body=call("GET",seller,staff,200)
    require(json.loads(body)==detail,"OIDC order unaffected")
    return {"oidcExtendedPositiveOperations":sorted(positive),"oidcExtendedDeniedOperations":sorted(denied),
            "oidcUploadExactReplay":"PASS","oidcPublicImageLifecycle":"PASS","oidcSellerReadRevocation":"PASS"}


def check_oidc_commercial(base, request, fixture, phase, change_grant):
    """STANDARD order lifecycle, independent persisted oracle and QR proof fence."""
    from decimal import Decimal
    tenant, foreign, item, role, qr = (str(uuid.UUID(fixture[k])) for k in
        ("tenant","foreignTenant","item","role","order"))
    require(phase in ("old","new"), "Commercial phase")
    def phase_ids(name):
        return tuple(str(uuid.UUID(fixture["standard"][name][key])) for key in
                     ("warehouse","order","competing"))
    warehouse, order, competing = phase_ids(phase)
    other_warehouse, other_order, other_competing = phase_ids("new" if phase=="old" else "old")
    require(len({warehouse,other_warehouse,order,competing,other_order,other_competing,qr})==7,"Distinct fixture identities")
    staff={"Authorization":"Bearer "+fixture["staff"]}
    buyer={"Authorization":"Bearer "+fixture["buyer"]}
    root="/api/v1/commercial/seller/tenants/"+tenant+"/orders/"
    def call(method,path,actor,expected,payload=None):
        headers=dict(actor)
        data=None
        if payload is not None:
            headers["Content-Type"]="application/json"
            data=json.dumps(payload).encode()
        status, response_headers, body=request(path,headers,method,data)
        require(status==expected,"OIDC commercial HTTP status")
        if expected>=400:
            require(not header_values(response_headers,"Link"),"Denied commercial navigation")
        return json.loads(body) if expected==200 else None
    def sql(query):
        # IDs are canonical UUIDs; the fixed loopback CI role is read-only in this probe.
        result=subprocess.run(["psql","-X","-qAt","-v","ON_ERROR_STOP=1","-h","127.0.0.1",
            "-U","rm","-d","rm_test","-c", "BEGIN READ ONLY; "+query+"; COMMIT"],
            env={**os.environ,"PGPASSWORD":"rm_ci_only"},capture_output=True,text=True,timeout=10,check=True)
        return json.loads(result.stdout.strip(),parse_float=Decimal)
    def snapshot(wh, target, rival):
        return sql(f"""SELECT json_build_object(
          'stock',(SELECT json_build_array(on_hand,reserved,row_version) FROM crm.inv_stock_balance
            WHERE tenant_id='{tenant}' AND location_id='{wh}' AND item_id='{item}'),
          'order',(SELECT json_build_array(status,fulfillment_mode,row_version) FROM crm.sales_order
            WHERE tenant_id='{tenant}' AND id='{target}'),
          'rival',(SELECT json_build_array(status,fulfillment_mode,row_version) FROM crm.sales_order
            WHERE tenant_id='{tenant}' AND id='{rival}'),
          'reservations',(SELECT coalesce(json_agg(json_build_array(state,quantity) ORDER BY id),'[]'::json)
            FROM crm.inv_stock_reservation WHERE tenant_id='{tenant}' AND order_id='{target}'),
          'rivalReservations',(SELECT count(*) FROM crm.inv_stock_reservation
            WHERE tenant_id='{tenant}' AND order_id='{rival}'),
          'events',(SELECT coalesce(json_agg(event_type ORDER BY event_type),'[]'::json)
            FROM crm.sales_order_status_event WHERE tenant_id='{tenant}' AND order_id='{target}'),
          'rivalEvents',(SELECT coalesce(json_agg(event_type ORDER BY event_type),'[]'::json)
            FROM crm.sales_order_status_event WHERE tenant_id='{tenant}' AND order_id='{rival}'),
          'movements',(SELECT count(*) FROM crm.inv_stock_movement
            WHERE tenant_id='{tenant}' AND location_id='{wh}' AND item_id='{item}'),
          'debits',(SELECT coalesce(json_agg(json_build_array(delta_quantity,balance_before,balance_after)
             ORDER BY id),'[]'::json) FROM crm.inv_stock_movement WHERE tenant_id='{tenant}'
             AND location_id='{wh}' AND item_id='{item}' AND source_type='SALES_ORDER' AND source_id='{target}'),
          'qr',(SELECT json_build_array(status,fulfillment_mode,row_version) FROM crm.sales_order
            WHERE tenant_id='{tenant}' AND id='{qr}'))""")
    def assert_state(s, state, stock, reservations, events, movements, debits):
        require(s["stock"][:2]==stock and s["order"][:2]==[state,"STANDARD"],"Commercial stock/order")
        require(s["reservations"]==reservations and s["events"]==sorted(events),"Commercial reservations/events")
        require(s["movements"]==movements and s["debits"]==debits,"Commercial movement oracle")
        require(s["rival"][:2]==["PLACED","STANDARD"] and s["rivalReservations"]==0
                and s["rivalEvents"]==["PLACED"],"Competing order no effect")
        require(s["qr"][:2]==["PLACED","PICKUP_PROOF_REQUIRED"],"QR proof boundary")
    before=snapshot(warehouse,order,competing)
    assert_state(before,"PLACED",[1,0],[],["PLACED"],1,[])
    if phase=="new":
        assert_state(snapshot(other_warehouse,other_order,other_competing),"COMPLETED",[0,0],
                     [["FULFILLED",1]],["PLACED","CONFIRMED","COMPLETED"],2,[[-1,1,0]])
    else:
        assert_state(snapshot(other_warehouse,other_order,other_competing),"PLACED",[1,0],[],["PLACED"],1,[])
    other_before=snapshot(other_warehouse,other_order,other_competing)
    confirm=root+order+"/confirm"
    fulfill=root+order+"/fulfill"
    payload={"warehouseId":warehouse}
    def denied(method,path,expected,actor,body=None):
        prior=snapshot(warehouse,order,competing)
        call(method,path,actor,expected,body)
        require(snapshot(warehouse,order,competing)==prior,"Denied command mutated database")
    for path,body in ((confirm,payload),(fulfill,None)):
        denied("POST",path,401,{},body)
        denied("POST",path,403,buyer,body)
        denied("POST",path.replace("/tenants/"+tenant+"/","/tenants/"+foreign+"/",1),403,staff,body)
    denied("POST",root+qr+"/fulfill",409,staff)
    denied("POST",fulfill,409,staff)
    denied("POST",confirm,400,staff,{})
    def grant(permission):
        return "/api/v1/tenants/"+tenant+"/iam/roles/"+role+"/permissions/"+permission
    change_grant("DELETE",grant("INVENTORY_RESERVE"))
    denied("POST",confirm,403,staff,payload)
    change_grant("PUT",grant("INVENTORY_RESERVE"))
    require(call("POST",confirm,staff,200,payload)=={"orderId":order,"status":"CONFIRMED","affectedLines":1},"Confirm DTO")
    confirmed=snapshot(warehouse,order,competing)
    assert_state(confirmed,"CONFIRMED",[1,1],[["ACTIVE",1]],["PLACED","CONFIRMED"],1,[])
    require(call("POST",confirm,staff,200,payload)=={"orderId":order,"status":"CONFIRMED","affectedLines":0},"Confirm replay DTO")
    require(snapshot(warehouse,order,competing)==confirmed,"Confirm replay no effect")
    denied("POST",root+competing+"/confirm",409,staff,payload)
    change_grant("DELETE",grant("INVENTORY_FULFILL"))
    denied("POST",fulfill,403,staff)
    change_grant("PUT",grant("INVENTORY_FULFILL"))
    require(call("POST",fulfill,staff,200)=={"orderId":order,"status":"COMPLETED","affectedLines":1},"Fulfill DTO")
    completed=snapshot(warehouse,order,competing)
    assert_state(completed,"COMPLETED",[0,0],[["FULFILLED",1]],["PLACED","CONFIRMED","COMPLETED"],2,[[-1,1,0]])
    require(call("POST",fulfill,staff,200)=={"orderId":order,"status":"COMPLETED","affectedLines":0},"Fulfill replay DTO")
    require(snapshot(warehouse,order,competing)==completed,"Fulfill replay no effect")
    denied("POST",root+competing+"/confirm",409,staff,payload)
    denied("POST",root+qr+"/fulfill",409,staff)
    detail=call("GET",root+order,staff,200)
    require(detail["order"]["id"]==order and detail["order"]["status"]=="COMPLETED"
            and detail["order"]["totalAmount"]==100 and detail["order"]["currency"]=="KZT"
            and len(detail["lines"])==1 and detail["lines"][0]["catalogItemId"]==item,"Commercial reopen")
    # Read-only oracle for the immutable event stream, not an HTTP-derived ordering.
    from datetime import datetime, timezone
    def history_oracle(target):
        return sql(f"""SELECT coalesce(json_agg(json_build_object(
            'id',id,'eventType',event_type,'occurredAt',occurred_at)
            ORDER BY occurred_at DESC,id DESC),'[]'::json)
            FROM crm.sales_order_status_event WHERE tenant_id='{tenant}' AND order_id='{target}'""")
    def normalized(rows):
        values=[]
        for row in rows:
            require(set(row)=={"id","eventType","occurredAt"},"Seller event wire fields")
            instant=datetime.fromisoformat(row["occurredAt"].replace("Z","+00:00"))
            require(instant.tzinfo is not None,"Seller event timezone missing")
            values.append((str(uuid.UUID(row["id"])),row["eventType"],instant.astimezone(timezone.utc)))
        require(len({row[0] for row in values})==len(values),"Duplicate seller history event")
        return values
    def verify_history(target, kinds):
        path=root+target+"/events"
        expected=normalized(history_oracle(target))
        require(sorted(row[1] for row in expected)==sorted(kinds),"Persisted event lifecycle")
        require(normalized(call("GET",path,staff,200))==expected,"Seller default history SQL order")
        for size in (1,2,100):
            pages=(len(expected)+size-1)//size
            gathered=[]
            for page in range(pages+1):
                actual=normalized(call("GET",path+f"?page={page}&size={size}",staff,200))
                require(actual==expected[page*size:(page+1)*size],"Seller ordered history page")
                gathered.extend(actual)
            require(gathered==expected,"Seller full history traversal")
        require(normalized(history_oracle(target))==expected,"Seller history read changed persisted events")
        return expected
    history_path=root+order+"/events"
    expected_history=verify_history(order,["PLACED","CONFIRMED","COMPLETED"])
    verify_history(competing,["PLACED"])
    verify_history(other_order,["PLACED","CONFIRMED","COMPLETED"] if phase=="new" else ["PLACED"])
    for suffix in ("?page=-1&size=1","?page=0&size=0","?page=0&size=101"):
        call("GET",history_path+suffix,staff,400)
    call("GET",history_path,{},401)
    call("GET",history_path,buyer,403)
    call("GET",history_path.replace("/tenants/"+tenant+"/","/tenants/"+foreign+"/",1),staff,403)
    call("GET",root+str(uuid.uuid4())+"/events",staff,404)
    change_grant("DELETE",grant("SALES_ORDER_READ"))
    try:
        call("GET",history_path+"?page=1&size=1",staff,403)
    finally:
        change_grant("PUT",grant("SALES_ORDER_READ"))
    require(normalized(call("GET",history_path,staff,200))==expected_history,"Seller history after grant restore")
    require(normalized(history_oracle(order))==expected_history,"Denied seller history changed events")
    require(snapshot(warehouse,order,competing)==completed,"Reopen no effect")
    require(snapshot(other_warehouse,other_order,other_competing)==other_before,"Independent hostname scope")
    return {"oidcCommercialPositiveOperations":["rmOidcSellerConfirm","rmOidcSellerFulfill"],
            "oidcCommercialDeniedOperations":["rmOidcSellerConfirm","rmOidcSellerFulfill"],
            "oidcCommercialStockOracle":"PASS","oidcCommercialReplay":"PASS",
            "oidcCommercialOversell":"PASS","oidcCommercialPickupProofFence":"PASS",
            "oidcCommercialGrantRevocation":"PASS","oidcCommercialReopen":"PASS",
            "oidcCommercialHistoryPagination":"PASS",
            "oidcCommercialPriorHostname":"PASS" if phase=="new" else "NOT_YET_APPLICABLE"}


def native_lifecycle(base, request, credentials, state_path, phase, management_fixture, completion, oidc_fixture):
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

    def management_lifecycle(root, role, user, prior_rule, owner, prior_job):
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
        jobs_before = {row["instanceId"]: row for row in read(report+"/jobs")["items"]}
        require(set(jobs_before) == {management_fixture["failedOld"], management_fixture["failedNew"]}
                | ({prior_job} if prior_job else set()), "Unexpected report jobs")
        positive.append("rmReportJobs")
        retry_id = management_fixture["failedOld" if phase == "old" else "failedNew"]
        retry_path = report+"/jobs/"+retry_id
        require(read(retry_path)["executionState"] == "FAILED", "Missing failed worker attempt")
        request_body = {"reportCode": "RM-R02", "calendarVersion": management_fixture["calendar"],
                        "lastClosedMonth": management_fixture["month"], "requestKey": "tls_"+uuid.uuid4().hex}
        _, first = call("POST", report+"/jobs", owner, 200, request_body)
        _, replay = call("POST", report+"/jobs", owner, 200, request_body)
        require(json.loads(first) == json.loads(replay), "Report replay identity")
        registered = str(uuid.UUID(json.loads(first)["instanceId"]))
        require(registered not in jobs_before and json.loads(first)["stage"] == "REGISTERED", "Report registration")
        positive.append("rmReportJobRegister")
        registered_path = report+"/jobs/"+registered
        detail = read(registered_path)
        require(detail["instanceId"] == registered and detail["executionState"] == "NOT_CLAIMED"
                and detail["calendarVersion"] == management_fixture["calendar"], "Report registered job detail")
        positive.append("rmReportJobDetail")
        call("POST", registered_path+"/retry", owner, 409)
        _, retried = call("POST", retry_path+"/retry", owner, 200)
        require(json.loads(retried)["executionState"] == "RETRY_PENDING", "Owner retry")
        _, retried_again = call("POST", retry_path+"/retry", owner, 200)
        require(json.loads(retried_again) == json.loads(retried), "Retry replay")
        positive.append("rmReportJobRetry")
        if phase == "new":
            require(set(completion) == {prior_job, management_fixture["failedOld"]}, "Publication evidence scope")
            for instance, evidence in completion.items():
                job = read(report+"/jobs/"+instance)
                require(job["executionState"] == "COMPLETED" and job["stage"] == "PUBLICATION_RECORDED", "Persisted report completion")
                headers, body = call("GET", report+"/"+instance, owner, 200)
                doc = json.loads(body)
                require(doc["instanceId"] == instance and doc["sizeBytes"] == evidence["size"], "Report publication identity")
                path = report+"/"+instance+"/content"
                one(headers, "Link", f'<{base}{path}>; rel="enclosure"')
                headers, data = call("GET", path, owner, 200)
                require(len(data) == evidence["size"] and hashlib.sha256(data).hexdigest() == evidence["sha256"], "Published XLSX bytes")
                one(headers, "Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                one(headers, "Cache-Control", "no-store")
                one(headers, "Content-Disposition", 'attachment; filename="report.xlsx"')
                one(headers, "Content-Length", str(evidence["size"]))
                one(headers, "X-Content-Type-Options", "nosniff")
                import io, zipfile
                with zipfile.ZipFile(io.BytesIO(data)) as workbook:
                    require(workbook.testzip() is None and "xl/workbook.xml" in workbook.namelist(), "Invalid XLSX package")
                require(storage_snapshot(management_fixture["tenant"], evidence["file"]) ==
                        f'AVAILABLE|CLEAN|{evidence["sha256"]}|{evidence["size"]}|RUSTFS|ACTIVE', "Published storage metadata")
                call("GET", path, {}, 401)
                call("GET", path, outsider, 403)
                call("POST", report+"/jobs/"+instance+"/retry", owner, 409)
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
        preview = {"revision": 2, "eventId": management_fixture["event"], "recipientId": user}
        _, body = call("POST", rule_path+"/preview", owner, 200, preview)
        require(json.loads(body) == {"matched": True, "plainText": "TLS "+management_fixture["order"]}, "Canonical event preview")
        positive.append("rmEvtPolicyPreview")
        transition = {"expectedVersion": 1, "state": "PAUSED"}
        _, body = call("PUT", rule_path+"/state", owner, 200, transition)
        require(json.loads(body)["state"] == "PAUSED", "EVT state")
        positive.append("rmEvtPolicyTransition")
        require(len(read(rule_path+"/history")["items"]) == 3, "EVT lifecycle history")
        positive.append("rmEvtPolicyHistory")
        require(len(read(policy)["items"]) == len(previous)+1, "EVT list")
        positive.append("rmEvtPolicyList")

        # Negative matrix uses actual existing objects as well as a missing job.
        missing_job = report+"/jobs/"+str(uuid.uuid4())
        request_body = {**request_body, "requestKey": "tls-denied-"+uuid.uuid4().hex}
        routes = [
            ("rmReportTemplates", "GET", report+"/templates", None),
            ("rmReportJobs", "GET", report+"/jobs", None),
            ("rmReportJobRegister", "POST", report+"/jobs", request_body),
            ("rmReportJobDetail", "GET", registered_path, None),
            ("rmReportJobRetry", "POST", retry_path+"/retry", None),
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
        require({row["instanceId"] for row in read(report+"/jobs")["items"]} == set(jobs_before) | {registered},
                "Denied report operation created a job")
        require(read(retry_path)["executionState"] == "RETRY_PENDING", "Denied retry mutated state")
        require(len(read(policy)["items"]) == len(previous)+1, "Denied policy operation created a rule")
        return rule, registered, {"managementTlsDiscovery": "PASS", "managementTlsSecurity": "PASS",
                      "managementTlsReportPublication": "PASS" if phase == "new" else "PENDING_WORKER",
                      "managementTlsPersistedJobs": "PASS" if phase == "new" else "SEEDED",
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
    management_owner = login("management")
    management_root = "/api/v1/tenants/" + str(uuid.UUID(management_fixture["tenant"]))
    rule, registered, management = management_lifecycle(management_root, management_fixture["role"],
        management_fixture["user"], prior_rule, management_owner, None if phase == "old" else saved["registeredJob"])
    logout(management_owner)
    oidc_admin = login("oidcAdmin")
    oidc = check_oidc_tls(base, request, oidc_fixture, oidc_admin,
        lambda method, path: call(method, path, oidc_admin, 204), storage_snapshot)
    oidc.update(check_oidc_extended(base, request, oidc_fixture,
        lambda method, path: call(method, path, oidc_admin, 204), storage_snapshot))
    oidc.update(check_oidc_commercial(base, request, oidc_fixture, phase,
        lambda method, path: call(method, path, oidc_admin, 204)))
    logout(oidc_admin)
    if phase == "old":
        state_path.write_text(json.dumps({"tenant": tenant, "role": role, "file": file_id,
                                          "user": user, "rule": rule, "registeredJob": registered}))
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
    result.update(oidc)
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
    parser.add_argument("--management-fixture", type=Path)
    parser.add_argument("--management-completion", type=Path)
    parser.add_argument("--oidc-credentials", type=Path)
    parser.add_argument("--native-phase", choices=("old", "new"))
    parser.add_argument("--ca-file", help="Optional private test CA; TLS hostname verification stays enabled")
    parser.add_argument("--connect-ip", help="Optional loopback TLS fixture address; preserves SNI and Host")
    args = parser.parse_args()
    if args.connect_ip and args.connect_ip not in ("127.0.0.1", "::1"):
        parser.error("Explicit connection override is restricted to loopback")
    if bool(args.fixture) != bool(args.sha):
        parser.error("--fixture and --sha must be supplied together")
    native_args = (args.native_credentials, args.native_state, args.native_phase, args.management_fixture, args.management_completion, args.oidc_credentials)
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
            management_fixture = json.loads(args.management_fixture.read_text())
            require(management_fixture["sha"] == args.sha, "Management fixture SHA")
            require(args.oidc_credentials.stat().st_mode & 0o077 == 0, "OIDC credential permissions")
            oidc_fixture = json.loads(args.oidc_credentials.read_text())
            require(oidc_fixture["sha"] == args.sha, "OIDC fixture SHA")
            completion = json.loads(args.management_completion.read_text()) if args.native_phase == "new" else {}
            result.update(native_lifecycle(args.base, request,
                json.loads(args.native_credentials.read_text()), args.native_state, args.native_phase,
                management_fixture, completion, oidc_fixture))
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

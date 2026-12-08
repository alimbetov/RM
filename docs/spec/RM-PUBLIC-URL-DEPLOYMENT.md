# RM public URL deployment contract

Single canonical public origin, independent from internal RustFS, database and identity-provider endpoints.

## Environment
```dotenv
RM_HOSTNAME=rm.example.kz
RM_URL_SCHEME=https
RM_URL_PORT=443
RM_CONTEXT_PATH=
RM_URL_STRICT_DEPLOYMENT=true
```
Examples are placeholders. With an external /rm prefix set RM_CONTEXT_PATH=/rm and configure ingress to strip /rm before sending traffic to the application. Do not append /api/v1 to the public base. For native browser security, leave the legacy native origin empty or configure the exact canonical HTTPS origin (without path). Secure host-only cookies and CSRF remain mandatory. A change of hostname requires a new browser session. No qualification flags are enabled by URL settings.

## Frontend
Fetch the existing GET /api/v1/health with the deployed external prefix. Read X-RM-Public-Base and X-RM-Api-Base. For same-origin clients use relative paths and the known deployment prefix. Use the canonical base for full OpenAPI paths and the API base only for paths relative to /api/v1. Parse Link headers as navigation hints, not authorization grants. Re-admit each target through its own endpoint. Never persist deployment-dependent URLs as business identities.

## OpenAPI deployment overlay
Run from repository root using the same environment as the application:
```bash
python3 scripts/qualification/render_rm_openapi.py --output /tmp/rm-openapi-deployment
```
Output must be a new directory separate from reviewed contracts. The command copies the reviewed contracts and replaces only their top-level servers property. It rejects path-level and operation-level server overrides. Original contracts remain unchanged. This is an offline deployment tool, not a new runtime endpoint.

Run focused tests:
```bash
python3 -m unittest discover -s scripts/qualification -p test_render_rm_openapi.py
```

## File and business navigation
Use FileUrlResolver or BusinessUrlResolver for typed links. Use PublicUrlResolver for canonical route expansion. Storage endpoints and object keys are not public URLs. Do not put raw access tokens, private storage paths or external integration URLs in Link headers. The resolver does not confer authorization.

## Qualification
Check origin parity between application health headers and rendered contracts, ingress prefix routing, allowed and rejected origins, link target authorization, no-store behavior and frozen OpenAPI compatibility. Record exact-SHA evidence before FAS closure. Frontend implementation is outside the observed backend source tree.

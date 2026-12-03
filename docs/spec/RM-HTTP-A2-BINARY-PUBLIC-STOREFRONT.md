# RM-HTTP-A.2 — Binary and public storefront transport

IMPLEMENTED / NOT QUALIFIED. Existing FILES synthetic-only restrictions remain.
Both new flags default false. Binary also requires rm.security.oidc.enabled=true.
- rm.security.binary.qualification-enabled: human bearer routes only
- rm.security.public-storefront.qualification-enabled: anonymous GET only

## Routes
- POST /api/v1/binary/tenants/{tenantId}/files/upload-intents
- PUT /api/v1/binary/tenants/{tenantId}/files/upload-intents/{fileId}/content (application/octet-stream, Content-Length 1..25 MiB)
- GET /api/v1/binary/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content
- POST /api/v1/binary/tenants/{tenantId}/catalog/items/{itemId}/public-images
- DELETE /api/v1/binary/tenants/{tenantId}/catalog/public-images/{publicRef}
- GET /api/v1/public/storefront/offers/{publicRef}
- GET /api/v1/public/storefront/images/{publicRef}

No native transaction spans upload, scan, decode or download. No native actor escapes its owning transaction.
Existing services perform admission, fenced upload, scan, storage checks, owner checks and public derivative checks.
Private downloads are octet-stream attachments; public images are sanitized PNG only. Bounded response buffers allow
service errors before response commit; no caching. Concurrent in-flight revocation semantics remain those of existing services.

## Remaining
Production AV/encryption qualification, ingress rate/size/time/concurrency limits, OIDC issuer/audience and revocation
qualification, HTTP tests, strict bearer JSON contract, exact SHA CI, typed error semantics, load tests and frontend wiring.
No production activation or public originals. No real personal files authorized by this increment.

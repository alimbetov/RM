# RM-HTTP-A.1 — Catalog, Storefront and Files native REST adapters

Status: IMPLEMENTED, NOT QUALIFIED. Native qualification flag remains false by default.
All actor-dependent requests are admitted by the existing native cookie/CSRF whitelist
and synchronous NativeSessionService.withActor. No actor IDs or tenant authority from body.
All services retain permission, transaction, row version and domain enforcement.
Existing immutable service records are reused as safe output DTOs; page envelope is explicit.

## Routes
- GET /api/v1/tenants/{tenantId}/catalog/items
- GET /api/v1/tenants/{tenantId}/catalog/items/{itemId}
- GET /api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices
- GET /api/v1/tenants/{tenantId}/catalog/items/{itemId}/history
- GET /api/v1/tenants/{tenantId}/storefront/{storefrontId}
- GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}
- GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price-history
- GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context
- GET /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr
- GET /api/v1/tenants/{tenantId}/files/upload-intents/{fileId}
- GET /api/v1/tenants/{tenantId}/files/customers/{customerId}/attachments
- POST /api/v1/tenants/{tenantId}/catalog/items
- POST /api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices
- POST /api/v1/tenants/{tenantId}/catalog/items/{itemId}/publish
- POST /api/v1/tenants/{tenantId}/catalog/items/{itemId}/archive
- POST /api/v1/tenants/{tenantId}/catalog/groups
- POST /api/v1/tenants/{tenantId}/storefront
- POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/publish
- POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/pause
- POST /api/v1/tenants/{tenantId}/storefront/offers
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/approve-kzt
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/publish
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/pause
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/hide
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/revoke
- POST /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/reissue
- POST /api/v1/tenants/{tenantId}/files/upload-intents
- POST /api/v1/tenants/{tenantId}/files/customer-attachments
- PUT /api/v1/tenants/{tenantId}/catalog/items/{itemId}/model
- PUT /api/v1/tenants/{tenantId}/catalog/items/{itemId}/translation
- PUT /api/v1/tenants/{tenantId}/catalog/groups/items/{itemId}/assignment
- PUT /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price
- PUT /api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context
- DELETE /api/v1/tenants/{tenantId}/files/customer-attachments/{attachmentId}

## Deliberately not exposed
- Raw storage, encryption keys, scanner, recovery, trusted report upload, autonomous FX execution.
- Binary transfer and public media approval require a distinct admission design: existing native actor
  is transaction-bound and must not be exported across streaming or independent work.
- Anonymous public card and media delivery require a separate explicitly admitted public route,
  ingress/rate controls and public-response qualification.
- No new OIDC issuer/token minting or service-identity authorization; existing commercial bearer remains unchanged.
- No speculative business endpoints where service methods do not exist (e.g. storefront offer list).
- Existing global error handler remains unchanged; legacy untyped stale-state errors still need typed HTTP mapping.
- Extended HTTP tests and PostgreSQL qualification deferred; no gate weakened.

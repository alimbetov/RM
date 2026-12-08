# RM-GAZ-URL-PACK-C — runtime origin and link integration
Baseline fd59523303f7f75c56511629c3b567346912fb1c. Candidate implementation; FAS and exact SHA pending.

Deployment: set RM_HOSTNAME, RM_URL_SCHEME=https, RM_URL_PORT=443, optional RM_CONTEXT_PATH=/rm, RM_URL_STRICT_DEPLOYMENT=true. Profiles prod/production also enforce the guard. External prefix must be stripped by reverse proxy before routing to the unchanged backend paths. Host-only Secure session cookies keep path /. Native qualification uses the canonical HTTPS origin if no separate origin is configured; strict mode rejects mismatch. No qualification flags enabled here.

GET /api/v1/health returns the existing JSON and adds X-RM-Public-Base and X-RM-Api-Base. Same-origin clients use the configured context prefix; bootstrap deployment must know the health path. Public card returns canonical and preview Link headers; native report detail returns enclosure; staged/not-scanned native upload intent returns edit-media. JSON DTOs unchanged. Links are not capabilities and never replace existing endpoint admission. No query or storage pointers exposed. Preserve no-store. No additional API operation added.

OpenAPI: frozen reviewed JSON and test exports remain origin-neutral (OpenAPI defaults to /). Deployment-specific consumer must set server URL to X-RM-Public-Base, not X-RM-Api-Base, because paths already include /api/v1. Runtime overlay automation and full HTTP tests remain open. Frontend code was not found in tree; deployment integration remains open.

FAS candidate operations: native upload intent creation/read, enterprise media intent creation, report detail, public card, health. Require HTTP integration assertions, hostile Host/forwarded header tests, native origin regression, full existing wire contracts and evidence provenance per SHA before marking AUDITED. No previous evidence superseded.

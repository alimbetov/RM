# RM-GAZ-URL.01–04 — public URL foundation
Baseline: fb806a8329ed528cddf206aaa5b0cfe3c0725111.
Status: candidate implementation; execution and FAS acceptance pending.

Public origin: RM_URL_SCHEME, RM_HOSTNAME, RM_URL_PORT (defaults to SERVER_PORT), RM_CONTEXT_PATH (external proxy prefix, not a change to MVC mappings). For TLS termination configure https/443 explicitly. DNS names and IPv4-style hostnames supported; IPv6 literals and arbitrary path variables are intentionally outside this increment. No request Host or forwarded headers used.

Native file upload, attachment content, media content (default CATALOG_MEDIA scope), report content and public storefront image routes share mapping constants with FileUrlResolver. Qualification-only binary adapter, gallery and storefront base mappings also use shared constants. Existing DTOs, session/OIDC admission, feature switches, storage providers and OpenAPI paths remain unchanged. Resolver is available for consumers; no new HTTP response links are exposed in this increment.

FAS candidates (NOT AUDITED on this SHA): PUT native upload content; GET native attachment content; GET native media content; GET report content; GET public image. Each needs existing HTTP positive/negative and revocation evidence plus URL mapping assertions and exact-SHA workflow provenance. No accepted evidence superseded. Follow-up: inventory remaining URL producers, typed query parameters and media scope, client/runtime configuration, production explicit-host admission, all API routes, OpenAPI server origin and per-operation FAS register acceptance.

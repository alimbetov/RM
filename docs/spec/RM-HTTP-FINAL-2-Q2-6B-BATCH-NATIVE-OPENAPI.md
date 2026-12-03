# FINAL.2-Q2.6B — Batch Native REST structural export

Baseline e1650e4eca3e565edb054a54e8a9ec152c272b1d. All 298 frozen Native method/path pairs are in scope, including IAM, employee lifecycle, CRM, tasks, sales, inventory, FX, picking, handover, returns, storefront and reference. Existing 36 reviewed-document operations retain their authored definitions. The other 262 are STRUCTURAL_DRAFT until semantic review. Neither label means production admission.

The existing IamNativeHttpQualificationTest exports an OpenAPI 3.1 document and a per-route review-gap report from actual MVC mappings, Java parameter annotations, generic record types and supported Jakarta constraints. It checks complete route equality, unique operation IDs, reviewed schema collisions and local references. Existing independent Security Allowlist equality remains mandatory. CSRF_ONLY is not a CSRF bypass: unsafe operations describe Origin, CSRF header and cookie. No runtime docs endpoint, new dependencies, data reads, security changes, or migration.

Run from repository root:
`mvn -B -ntp -Dtest=IamNativeHttpQualificationTest#exportCompleteNativeOpenApiStructuralContract test`

Output: target/qr07-full-pg/native-openapi/rm-native-v1.openapi.json and rm-native-v1-review.json. The existing full PostgreSQL regression artifact includes this directory; no workflow inventory change. Review report contains types and schema gaps, never live payloads or token examples.

Limits: Java records are structural inference, not Jackson runtime serialization proof. Non-record/recursive types are explicitly unresolved, ResponseEntity dynamic statuses use 2XX unless verified, Java regex and Digits retain extensions pending cross-language review. Nullability, service-level invariants, permissions, full error matrix and serialization need explicit verification. Existing authored contracts remain unchanged. Local compile and test not executed. Exact-SHA qualification and production HOLD.

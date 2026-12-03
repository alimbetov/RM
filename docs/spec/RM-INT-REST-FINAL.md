# RM INT-REST.1 / INT-REST.3A — Native analytical read candidate

Qualification only. Three POST queries: metrics/query, conclusions/pattern, conclusions/factors under /api/v1/tenants/{tenantId}/intelligence. Native session, CSRF and existing owner authorization required. Explicit warehouses, existing metric scope validation, bounded windows and typed quality retained. No arbitrary source, projection mutation, cause automation or publication.

Native principal stays inside its writable READ_COMMITTED session transaction. The analytical admission joins that transaction; its existing independent read-only REPEATABLE_READ snapshot remains unchanged. Non-native callers still require no ambient transaction. Existing analytical authorization locks remain held until the session command ends.

Native inventory grows from 311 to 314 routes. Existing reviewed OpenAPI documents unchanged; generated structural contracts require semantic review. Runtime positive, deny, revocation, pool/lock and exact-SHA evidence pending. UP-24/26/27/28 remain open. Production HOLD.

# RM-HTTP-R1.1A — Organization location HTTP adapter

Baseline IAM FINAL-Q: a864d29fa8dce2de0d04f9388a3c1ec77b88d44c; 46 successful, 1 skipped (module-postgresql), mandatory development-admission and exact-sha-manifest PASS. Production admission remains HOLD.

Qualification-only native session namespace: /api/v1/tenants/{tenantId}/organization/locations.
GET collection (type/status/name, page=0,size=20; explicit items/page/size/totalElements/totalPages), GET /{locationId}, POST collection (201), PUT /{locationId}, POST /{locationId}/deactivate, /reactivate, /close. Mutations of existing records require explicit nonnegative expectedVersion. No DELETE, no raw actor ID, no entity serialization. Existing business authorization, KATO validation, CAS, inventory blockers and audit remain unchanged. Native cookie, origin, CSRF and transaction-bound VerifiedActor reused; security allowlist expanded only for these routes; all other organization routes denied. Existing OIDC commercial namespace unchanged.

New qualification: anonymous/bearer/missing CSRF denial via real MVC chain. Positive lifecycle, tenant isolation, stale CAS and error contract HTTP evidence remain mandatory in next qualification increment. Existing generic IllegalStateException mapping is not reclassified by message. Currency policy HTTP deferred. BSR-DEC-01 normative conflict not resolved here. No production enablement. Runtime status NOT_RUN for this increment.

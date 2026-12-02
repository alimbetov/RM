# FINAL.2-Q2.6C.2 — Runtime serialization and error matrix

Baseline 8e80e4eccf25fb1ee0cc7220f37bc7b55ce10f1d. The preceding commit's push CI was not reported at initial inspection. Scope remains Native qualification-only; no route, database migration, service workflow or dependency added.

Added four tests in the existing IamNativeHttpQualificationTest context:
- 298 frozen routes: wrong origin and bearer rejection; all 183 unsafe methods reject absent CSRF header; all 291 SESSION routes reject anonymous callers even with valid CSRF. Total 1070 negative HTTP requests, asserting safe RFC 9457 body, content type and cache headers.
- Every actual Native RequestBody handler: unknown field, duplicate key and trailing JSON rejected using a synthetic native session and CSRF; additionally require HttpMessageNotReadableException so unrelated path/query errors cannot masquerade as JSON rejection. This does not imply valid business commands are qualified.
- Application Jackson serialization of 11 explicit sensitive DTO shapes and negotiated-price agreedRevision/null semantics. Synthetic records only; intentional token/proof response fields remain.
- MVC HandlerExceptionResolver matrix for typed CRM, organization, sales/picking, Tasks, IAM, KATO, general and rate-limit errors. Exceptions injected into the resolver, not service methods: verifies actual advice selection and wire response, not reachability of each error in every route.

Runtime defect fixed: RmSecurityProblems 503 omitted Retry-After while RmProblems supplies 60. Export now describes common 401/403, SESSION 503 and Retry-After; native filter no-store on responses. No change to access policy.

Unverified at save time: compile/test execution of this SHA; no full per-operation success serialization, service-level RBAC, idempotency, version/replay or complete domain error reachability proof. Structural drafts remain drafts. Production HOLD.

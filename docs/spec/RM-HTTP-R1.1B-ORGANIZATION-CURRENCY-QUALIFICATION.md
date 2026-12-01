# RM-HTTP-R1.1B — Organization Currency Policy & HTTP Qualification

Baseline 841e17a7b635882203a2f68b3c8927e805e41c15: 46 checks successful, 1 skipped, Development and Exact-SHA Admission PASS. IAM function frozen. New SHA NOT_RUN at authoring.

Currency native qualification endpoints under /api/v1/tenants/{tenantId}/organization/currency-policy: GET root, POST /initialize, GET /allowed, PUT /allowed/{currency}/{purpose}, PUT /pricing-anchors/{currency}. Explicit enabled and expectedVersion required on updates. Existing owner-only authorization, KZT rules, ISO validation, currency purpose restrictions, CAS, audit preserved. Security allowlist extended narrowly. No OIDC or production exposure.

Organization expected lifecycle and currency conflicts now use typed IllegalStateException subclass with stable codes and scoped 409 ProblemDetail. Existing exception messages and business predicates retained. Unknown IllegalStateException still maps to internal error. No message matching. Existing not-found IllegalArgumentException remains 400 pending a typed not-found contract. No schema changes.

New integrated MockMvc journey exercises native registration/login, owner provisioning, explicit owner working role, location create/read/list/update/pause/reactivate/close, stale version and terminal conflict, permission revocation and zero denied effects, currency initialization/read/allowlist/anchor/revoke, mandatory KZT, stale version and missing CAS, foreign tenant denial, CSRF and logout. Test uses real persisted service state, no mocked authorization. CI execution not yet confirmed. Independent cross-tenant existing tenant/employee, concurrency and production ingress qualification remain separate evidence; BSR-DEC-01 not changed. No production admission.

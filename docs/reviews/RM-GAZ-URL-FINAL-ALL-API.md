# RM-GAZ-URL-FINAL — all native routes and shared HTTP qualification
Baseline 594514dea930b6e10c845fdd611b0d2e9675a588. Source candidate, no executed evidence.

The native qualification context now derives its allowed browser origin from rm.url configuration, not the legacy independent origin. All frozen native negative-admission operations and runtime malformed-body operations construct request URIs using the registered operation resolver. Existing 361 route / 1273 negative check cardinalities are preserved. Relative MockMvc calls elsewhere remain valid route tests; external issuer and storage fixture endpoints intentionally independent.

The existing complete native OpenAPI export also qualifies every enabled application /api/v1 mapping in the context against the actual resolver, checks a second host/port/context prefix, and exercises health headers with hostile Host values. It runs in existing CI selection wherever the export test runs. It does not exercise every business success path, disabled mapping or actual ingress migration. No new endpoints or relaxed authorization.

FAS register remains open pending per-operation runtime evidence, complete enabled profile coverage and exact-SHA results.

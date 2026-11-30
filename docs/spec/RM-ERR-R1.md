# RM-ERR-R1 — Global error handling and API contract standardization

Status: R1.0 SOURCE REVIEW (partial) / RFC BASELINE / IMPLEMENTATION AND TRANSPORT HOLD.
Reviewed base_dev SHA: `ba105dea7330e9660aee022f6db8db561e7d9d26`.
Normative precedence: [Platform Standard R2 §21.5](../architecture/RM-PLATFORM-STANDARD-R2.md), [SFC COMMON C4–C6, COMMON-G01](RM-SFC-COMMON-R1.md), [MVP freeze](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md). This RFC elaborates the existing ProblemDetail contract; does not waive G1/G2 or authorize controllers, endpoints, OIDC activation or changes to business behavior.

## R1.0 — source findings

Recursive tree: 1,108 entries, 348 production Java files. Path inventory across all packages; targeted source review, not a complete semantic call-site audit. GitHub Actions returned 23 completed successful workflow runs on reviewed SHA; this is historical evidence, not qualification of this RFC or proof of all mandatory checks.

| ID | Source (reviewed SHA) | Observed finding | Action |
|---|---|---|---|
| ERR-G01 | autoorder/CommercialReadErrorHandler.java | Scoped advice emits Map with code only; matches exception message substrings for not-found; all IllegalStateException become 409 | preserve current compatibility until G2; replace substring logic with reviewed typed mappings |
| ERR-G02 | inventory/InventoryReservationService.java:84,89,135 | Insufficient stock and disappeared/inconsistent balance share IllegalStateException | distinguish business conflict from invariant failure |
| ERR-G03 | catalog/CatalogItemService.java:175–189; crm/CrmCustomerService.java:193,210,265,291 | invalid input, missing object, stale state, idempotency mismatch and internal failures overlap generic types | classify individual throw sites; ambiguous combined conditions stay fail-closed |
| ERR-G04 | iam/TenantRoleService.java:243,262; evt/EventPolicyService.java:92 | SecurityException can encode object not-found or access denial | preserve non-disclosure, no permission bypass |
| ERR-G05 | iam/RmOidcHttpSecurity.java; iam/OidcJwtConfiguration.java | filter chain handles authentication outside MVC; no shared problem serializer configured in this chain | future entry point + access denied handler, retain bearer protocol/disabled fail-closed |
| ERR-G06 | sales/SalesPickupHandoverService.java:248,254,315; sales/SalesReturnPhysicalService.java:62–67 | replay conflict and inconsistent receipt/missing proof differ in semantics | stable domain codes, internal invariants generic externally |
| ERR-G07 | files/FileMetadataService.java:26–46; files/FileUploadCompletionService.java:48,62 | size/MIME/input, reserved report upload key, integrity failure and malware rejection need distinct reviewed classifications | no file names, malware engine details, paths or payload leakage |
| ERR-G08 | organization/TenantCurrencyPolicyService.java:118–130,229; fx/FxRateRefreshService.java:45–54; fx/SkuFxSellerApprovalService.java:74 | policy, version, initialization and provider failure mixed | distinguish business policy, dependency availability, configuration and internal faults |
| ERR-G09 | tasks/TaskService.java:111,161,192; tasks/TaskTimingQueryService.java:29,44 | typed string codes coexist with broad exception classes | preserve codes where safe; distinguish unsupported DB/internal from missing object |
| ERR-G10 | intelligence/MetricQueryService.java:56; AnalyticalJobService.java:57; GenerationRebuildService.java:44,74; NativeBookedReportEvidenceService.java | business/read and worker/invariant failures coexist | explicit worker disposition separate from HTTP mapping |
| ERR-G11 | security/kms/TenantCryptoService.java:50–51; KmsDeploymentGuard.java:18–21; audit/AuditRetentionService.java:36,50 | crypto/config and maintenance faults | generic client detail, safe restricted diagnostics; preserve startup fail-closed |
| ERR-G12 | storefront/StorefrontManagementService.java:77–106; autoorder/PublishedQrCheckoutService.java:59,69; geo/KatoLocationPolicy.java:17–21 | stale, public QR unavailable and validation conditions | conceal QR/tenant existence as defined by object policy |
| ERR-G13 | architecture/SupportedLocale.java; CommercialReadErrorHandler.java | product locales kk, ru, en, zh-Hans; scoped handler lacks localized messages | use canonical locale rules and complete safe message bundles |

Existing HTTP compatibility evidence: CommercialOidcHttpQualificationTest tests anonymous/invalid bearer 401 and unlinked subject 403. Do not change assertions to hide regressions. Full lexical/semantic inventory, all catches, scheduler/retry/transaction contracts, configuration, tests and existing API consumers remain NOT PROVEN. FINANCE, MARKETING, SUBSCRIPTION and any domain without a reviewed failure path require explicit applicable/N/A disposition with evidence.

## R1.1 — shared kernel contract (target)

Use one registry of immutable public codes, categories, safe localization keys and permitted typed public parameters. Domain ownership of codes; no HTTP/Spring MVC dependency in domain exceptions. Keep existing exception class and message contracts until callers/catches/assertions/rollback/retry impact reviewed. A RuntimeException-based typed hierarchy may be introduced incrementally; no mass replacement or blanket wrapping. Do not classify based on message, arbitrary cause message, SQL text, exception class alone, or substring. Unknown/unregistered faults fail to INTERNAL_ERROR and 500 at the HTTP boundary. Do not expose enum names or raw exception messages automatically. Keep internal reason separate from public code. No silent swallowing or new shared audit writer.

Target starter mappings (names proposed; existing codes retained as compatibility aliases when necessary):
| Category | HTTP | Public code example | Rule |
|---|---:|---|---|
| INPUT_INVALID | 400 | INVALID_REQUEST | JSON/UUID/enum/DTO format or reviewed input error |
| AUTHENTICATION_REQUIRED | 401 | AUTHENTICATION_REQUIRED | retain RFC 6750 WWW-Authenticate where applicable |
| FORBIDDEN | 403 | ACCESS_DENIED | authenticated lack of permission, only when existence disclosure allowed |
| NOT_FOUND_OR_HIDDEN | 404 | RESOURCE_NOT_FOUND | same safe response for absent and concealed foreign object |
| BUSINESS_CONFLICT | 409 | COMMAND_CONFLICT, INVENTORY_INSUFFICIENT_STOCK | state/version/replay conflicts, only after authorization |
| PAYLOAD_LIMIT | 413 | PAYLOAD_TOO_LARGE | actual body/upload size limit |
| MEDIA_TYPE | 415 | UNSUPPORTED_MEDIA_TYPE | unsupported request media type |
| THROTTLED | 429 | RATE_LIMITED | only actual admission/rate limiter; Retry-After when known |
| INTERNAL | 500 | INTERNAL_ERROR | programming/invariant/unclassified DB/crypto faults |
| DEPENDENCY_UNAVAILABLE | 503 | SERVICE_UNAVAILABLE | verified temporary dependency outage only |

Existing stable strings such as EVT_VERSION_CONFLICT, TASK_STALE_VERSION, HANDOVER_IDEMPOTENCY_CONFLICT, TENANT_CURRENCY_STALE_VERSION are candidates, not automatically public. Constraint violations translate to a business code only with exact known constraint, operation context and correct tenant scope; otherwise 500. No blanket DataIntegrityViolationException→409. No blanket SecurityException→403 or IllegalArgumentException→400. Preserve original cause internally without serialization. No retry on auth, validation, or business conflict; transient retry only with existing durable job/idempotency policy, bounded budget, no retry of unknown mutation outcome without receipt/reconciliation. Preserve abstention, no-data and normal empty results as success/domain outcomes, not exceptions.

## R1.2 — future HTTP adapter (G2 only)

Use Spring ProblemDetail (RFC 9457), application/problem+json; status matches HTTP. Fields: type (about:blank or registered stable type URI), title, status, safe detail, code, traceId if available; optional violations [{field,code,message}] only for known public request fields. Omit instance or use safe route template, never URL query/token. Never return SQL, stack, class, causes, arbitrary rejected values, PII, IDs revealing foreign resources, auth credentials or keys. No 200-with-error envelope. 405/406 and other framework HTTP semantics remain correct; preserve Allow, WWW-Authenticate and Retry-After as applicable. Error serialization must not recurse on localization/serialization failure. Do not write a replacement body after response committed/stream started.

GlobalExceptionHandler (one MVC owner, scoped legacy advice migration with precedence tests) and Security AuthenticationEntryPoint/AccessDeniedHandler share a ProblemDetail factory but no new controllers. Explicitly handle MVC binding, malformed JSON, method validation, known domain codes and unexpected errors. Disabled OIDC remains deny-all except existing health rule. Public QR, human, workload and platform identity remain separate. Security disclosure rules dominate business error detail. No endpoints, route changes, new filter chain, or advice registration in R1.0/R1.1.

Localization: SupportedLocale kk, ru, en, zh-Hans; proposed deterministic fallback en, no new locales. Language negotiation at transport edge; stable codes/status independent of locale, Content-Language when applicable. Translate trusted message templates only; no exception messages. No raw rejected values in field violations. Verify complete bundles and safe fallback.

Observability: use existing trusted trace context, or server-generated bounded opaque identifier when transport admitted. Never trust arbitrary incoming correlation header; no auth dependence on trace ID. One owner logs unexpected failure, restricted access; no raw exception/stack if it can contain secrets/PII, sanitize. Metrics low-cardinality category/public code, operation template; no user/tenant/trace IDs as labels. Expected conflicts not ERROR spam. Audit remains domain-owned, atomic and append-only; no duplicated writes.

## Execution / qualification sequence

- R1.0A: run lexical inventory over all production sources; classify every candidate and relevant indirect/catch/translation path. Record path, line, owner, callers, current type/message contract, category, public code/visibility, transport applicability, retry and rollback policy, evidence. Regex output is candidate discovery, not completeness proof. Review overloads, generated code, multiline constructs, JPA/JDBC translations, worker failures, security filters, existing tests.
- R1.1A: registry and framework-independent classifier contract tests; no active MVC components. Unique immutable codes; unknown fallback; safe params; locale coverage. Review RFC compatibility with COMMON-G01 before migration.
- R1.1B: incremental IAM/ORG/CRM/CATALOG/SALES/QR/INVENTORY/PICKING/RETURNS/TASKS/FILES/FX/EVT/INTELLIGENCE/REPORTING and remaining domain owner migrations, only verified error gaps. No business expansion. Preserve checked exception signatures, rollback rules, locks, fail-closed behavior, scheduler terminal/retry states, idempotency. Existing H2/PG tests plus focused regression (including populated upgrade if affected).
- R1.1Q: cross-tenant A/B/AB, revoked/disabled, missing vs foreign, same unauthorized response, stale version, same/different replay, constraint and unknown failures, crash before/after commit, no partial writes and no duplicate audit. Zero unclassified public candidates, zero known leakage or blanket message mapping in new code. Service Freeze remains independent.
- R1.2A–Q (only after G1 / explicit transport admission): shared problem factory, MVC advice and Security adapters, existing route compatibility and MockMvc contract tests, real OIDC security review. No new business controllers in this RFC. Verify 400/401/403/404/409/413/415/429/500/503, HTTP status/body/headers, unexpected errors, localization, trace, committed response, disabled OIDC, no disclosure.
- R1.Q: exact candidate SHA, full mandatory CI, independent SQL invariants and evidence manifests; do not claim GREEN based on prior SHA. No main/production activation.

R1.0 tooling: `python3 scripts/qa/audit_error_contracts.py --root . > /tmp/rm-error-candidates.json` (run in repo root; read-only, standard library). Counts are lexical candidates, not unique semantic errors. No raw exception messages emitted. Do not gate CI on raw count; manually reconcile semantic coverage.

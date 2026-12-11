# RM-GAZ-FE-READY-R0 / R1A.1 — controller closure work queue and native auth rate-limit contract

Reviewed parent: 7063ac5a8588c9fd4d0bb5d180ae69e061852120. Owner priority R0/R1A–E. GAZ-01 Maven recovery remains in process (B.2C); no gate substitution. Feature Freeze ACTIVE, business/production HOLD. No API expansion.

R0 observed 25 push workflow records at parent (19 queued, 6 pending); no fresh admission asserted. B.2C preserves migration evidence; residual W3/EVT lifecycle and actual three clean cycles remain open. Do not cancel/re-run predecessor workflows merely for this independent package.

## R1A–E exact inventory

Reconciled historical controller/page matrix v0.4, frozen Native/non-Native route inventories and canonical register at reviewed parent: 378 active routes, 106 FAS entries (93 active/13 staged), 186 active routes across these five Java packages, 17 historically registered, 169 residual. Machine-readable [work queue](../frontend/r3/fe-ready-r1-workqueue.json) is a planning projection only, not a second FAS register. It deliberately never enables UI actions. Recheck current applicability and actual evidence per route before acceptance. Counts include organization FX and CRM customer intelligence/communications by Java owner, not business grouping.

| Package | Active | Historical registered | Residual |
|---|---:|---:|---:|
| R1A | 75 | 0 | 75 |
| R1B | 12 | 2 | 10 |
| R1C | 15 | 0 | 15 |
| R1D | 61 | 0 | 61 |
| R1E | 23 | 15 | 8 |

## FE-READY-AUTH-001 — typed rate-limit response

Source-confirmed contract deficiency: NativeAuthHttpAdmission invokes bounded limiter for five public auth POSTs, RmHttpErrorHandler maps NativeRateLimitException to 429 AUTH_RATE_LIMITED, RmProblems emits application/problem+json, no-store, Retry-After: 60; NativeOpenApiQualificationExport already identifies these five routes. Auth authored candidate omitted explicit 429. Add this response and bounded schema to login, registration, verification, reset request and confirmation only. CSRF bootstrap and logout unchanged. Candidate status unchanged; no new routes, grants, DTO or runtime behavior. Existing RmNativeHttpSecurity explicit permitAll admission still requires canonical Origin/CSRF on unsafe methods. URL standard N/A: no URL producer or routing change; contract stays origin neutral. Static inverse transformation restores original contract semantically. Added targeted handler/authored-contract JUnit regression; Maven/PG execution NOT RUN. No FAS promotion.

## Evidence reuse queue

- IAM: existing lifecycle report RM-FAS-IAM-R01-BC; Native HTTP loginCookieTenantReadAndLogout, nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp, recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions, selfProfileAndSessionContract, invitationCodeRevocationRotationExpiryAndTenantBinding, enterpriseVersionedInvitationAndDomainAdmission. Reconcile per-route positive/negative, rate admission, DTO, persistent session/revocation, tenant and owner scope. No blanket 75-route promotion.
- Organization: RM-FAS-ORGANIZATION-R01-D historical 28 named PG service cases; organizationLifecycleAndCurrencyPolicyUseNativeAdmission. Per-route HTTP and independent stock/lifecycle effect evidence required.
- Catalog: RM-FAS-CATALOG-R1 FE-CAT-001/002/003; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; existing CatalogQualificationTest. Preserve typed 409 and concurrency invariants.
- CRM: RM-FAS-CRM-LINK-R1; fasCrmCustomerContactArchiveRestorePreservesHistory, nativeIntelligenceOverviewChecksDtoAndFreshPermissions and xdCrmOffboardIndependentCommitOrdersAndKmsContinuityPg. Reconcile actor-specific permissions, persisted history and no effects; no extrapolation to all 61.
- Storefront: RM-FAS-STOREFRONT-THIRD-ACCEPTANCE and subsequent canonical register entries; use eight actual unregistered route keys in work queue, not older residual counts.

Next: R1A.1-RQ actual regression and fresh manifest, then IAM auth/access/session operation-specific evidence review with independent artifact verification. R1B–E remain open. No controller closure or frontend enablement claimed. Canonical FAS unchanged at 106.

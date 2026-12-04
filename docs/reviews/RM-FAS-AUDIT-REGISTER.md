# RM-FAS-AUDIT-REGISTER — canonical FAS closure register

Policy: [RM-FAS-ALL-R1](../spec/RM-FAS-ALL-R1.md) and [RM-FRONTEND-API-BUSINESS-AUDIT-R1](../spec/RM-FRONTEND-API-BUSINESS-AUDIT-R1.md), RM-FAS-FINAL mode.
Initialization baseline: 2473061da034e007563df8e1e5712e2a206578df. This register is an evidence index, not an assertion that all baseline work has been reviewed or executed. Scope: approved 59 BSR scenarios and previously approved extensions only.

## 1. Accepted AUDITED operations and controllers

Accepted evidence below is scoped to its exact SHA. Import prior evidence only after validating applicable scope, execution and provenance.

| Module | Controller / operation (HTTP method + path) | Level (operation/controller) | Accepted exact SHA | Closed finding IDs / scenario IDs | Test methods and required workflow run/job/attempt | Artifact URI and SHA-256 | Evidence applicability / disposition | Module report |
|---|---|---|---|---|---|---|---|---|
| Storefront | `GET /api/v1/public/storefront/offers/{publicRef}` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | PUBLIC_OFFER_CARD | readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; publicHttpContractHidesRevokedAndUnprovenImages; fasPublicStorefrontOpenApiMatchesAnonymousHandlers; realStorefrontMediaUsesClamdRustFsAndPublicHttp; RegionalPublicAvailabilityQualificationTest (4 passed); [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952); [real infra 47266824954 / 144819390342 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824954/job/144819390342) | [PG](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3`; [real infra](https://github.com/alimbetov/RM/actions/runs/47266824954/artifacts/15812461362) SHA-256 `91e0aca8aa75d01dd5b4468186cc76a5260fab10587a36a6880ba85c03b8ea86` | AUDITED — bounded anonymous read scope; production HOLD; current release gate separate | [First acceptance](RM-FAS-STOREFRONT-FIRST-ACCEPTANCE.md) |
| Storefront | `GET /api/v1/public/storefront/images/{publicRef}` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | PUBLIC_IMAGE_PROJECTION | publicHttpContractHidesRevokedAndUnprovenImages; fasPublicHttpImageFollowsQrRotationAndMediaRevocation; revokeDuringBinaryIoNeverEmitsPreviouslyAdmittedBytes; corruptBinaryQuarantinesAdmittedDerivativeAndEmitsNothing; fasPublicStorefrontOpenApiMatchesAnonymousHandlers; realStorefrontMediaUsesClamdRustFsAndPublicHttp; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952); [real infra 47266824954 / 144819390342 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824954/job/144819390342) | [PG](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3`; [real infra](https://github.com/alimbetov/RM/actions/runs/47266824954/artifacts/15812461362) SHA-256 `91e0aca8aa75d01dd5b4468186cc76a5260fab10587a36a6880ba85c03b8ea86` | AUDITED — bounded anonymous read scope; production HOLD; current release gate separate | [First acceptance](RM-FAS-STOREFRONT-FIRST-ACCEPTANCE.md) |
| Storefront | `kz.rm.storefront.PublicStorefrontController` | controller | `06207971927514294eb0ef11711e9eab3512e98a` | PUBLIC_OFFER_CARD; PUBLIC_IMAGE_PROJECTION | Both preceding route evidence sets (2/2); no broader seller controller promotion; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952); [real infra 47266824954 / 144819390342 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824954/job/144819390342) | [PG](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3`; [real infra](https://github.com/alimbetov/RM/actions/runs/47266824954/artifacts/15812461362) SHA-256 `91e0aca8aa75d01dd5b4468186cc76a5260fab10587a36a6880ba85c03b8ea86` | AUDITED — bounded anonymous read scope; production HOLD; current release gate separate | [First acceptance](RM-FAS-STOREFRONT-FIRST-ACCEPTANCE.md) |

| Storefront | `GET /api/v1/tenants/{tenantId}/storefront` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | FE-STO-001; SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; 0/1 discovery, rediscovery, revoked MANAGE denial; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3` | AUDITED — bounded operation evidence; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |
| Storefront | `GET /api/v1/tenants/{tenantId}/storefront/{storefrontId}` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | FE-STO-001/005 (detail scope); SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; StorefrontManagementQualificationTest.grantsAreRequiredAndForeignStorefrontIsNotAddressable; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3` | AUDITED — bounded operation evidence; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |
| Storefront | `POST /api/v1/tenants/{tenantId}/storefront` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | FE-STO-005 (create scope); SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; StorefrontManagementQualificationTest.sellerCanCreatePublishPauseAndResumeWithAuditAndStaleCheck; grantsAreRequiredAndForeignStorefrontIsNotAddressable; duplicate 409 and SQL singleton; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3` | AUDITED — bounded operation evidence; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |
| Storefront | `POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/publish` | operation | `06207971927514294eb0ef11711e9eab3512e98a` | FE-STO-003 (publish scope); SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; StorefrontManagementQualificationTest.sellerCanCreatePublishPauseAndResumeWithAuditAndStaleCheck; managementAndPublicationPermissionsAreIndependent; grantsAreRequiredAndForeignStorefrontIsNotAddressable; [W3 PG 47266824913 / 144819384952 attempt 1](https://github.com/alimbetov/RM/actions/runs/47266824913/job/144819384952) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47266824913/artifacts/15811323209) SHA-256 `dc9b274dffb0e38bbc706e2562d7e83350d1efdb0ef3eafb397bbb91825d9fd3` | AUDITED — bounded operation evidence; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |

| Storefront | `POST /api/v1/tenants/{tenantId}/storefront/{storefrontId}/pause` | operation | `229927bb5d7b4cd392b050d4dcbfed19cd109f19` | FE-STO-003 (pause scope); SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; StorefrontManagementQualificationTest 16/16 including sellerCanCreatePublishPauseAndResumeWithAuditAndStaleCheck, postgresAdmittedSellerCommandCompletesBeforePermissionRevoke, postgresCommittedStorefrontPauseBlocksNewCheckoutWithoutPartialOrder; [W3 PG 47288594867 / 144891222740 attempt 1](https://github.com/alimbetov/RM/actions/runs/47288594867/job/144891222740) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47288594867/artifacts/15819811068) SHA-256 `9d13900fb56ada4d0ae2f9c693565b2d5df3b679bb7fabd2ba548ab6e154616b` | AUDITED — DRAFT denial and fresh replay; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |
| Storefront | `kz.rm.storefront.StorefrontManagementController` | controller | `229927bb5d7b4cd392b050d4dcbfed19cd109f19` | FE-STO-001/003/005 (management scope); SELLER_STOREFRONT_REOPEN | IamNativeHttpQualificationTest.readyPickerOffboardingAndRehireUseNativeHttp; reversePickerOffboardingAndRehireUseNativeHttp; catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers; StorefrontManagementQualificationTest 16/16 including sellerCanCreatePublishPauseAndResumeWithAuditAndStaleCheck, postgresAdmittedSellerCommandCompletesBeforePermissionRevoke, postgresCommittedStorefrontPauseBlocksNewCheckoutWithoutPartialOrder; [W3 PG 47288594867 / 144891222740 attempt 1](https://github.com/alimbetov/RM/actions/runs/47288594867/job/144891222740) | [W3 evidence](https://github.com/alimbetov/RM/actions/runs/47288594867/artifacts/15819811068) SHA-256 `9d13900fb56ada4d0ae2f9c693565b2d5df3b679bb7fabd2ba548ab6e154616b` | AUDITED — all five management routes; production HOLD | [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) |

Use full controller class name or exact HTTP route. A controller-level row must cover all applicable operations and journeys; retain operation-level evidence even if controller closure is pending. Do not insert a row lacking proof. An unrelated code change does not erase historic evidence but current release admission still requires its own exact SHA.

## 2. Module progress index (initial checkpoints, not execution evidence)

| Module | Track | Current recorded checkpoint | Final module conclusion |
|---|---|---|---|
| IAM | A | Review/open | Pending |
| Organization | A | Review/open | Pending |
| KMS | A | Owner journey qualification open | Pending |
| COMMON | A | Review/open | Pending |
| GEO | A | Review/open | Pending |
| CRM | B | FE-CRM-001 repair saved; two legacy CONTACT_NOT_FOUND assertions reconciled (execution pending); FE-CRM-002 buyer-consent lifecycle typed conflict candidate; native replay/revoke/stale/terminal evidence source; execution pending | [RM-FAS-CRM-LINK-R1](RM-FAS-CRM-LINK-R1.md) — NEEDS_REWORK |
| Tasks | B | Lifecycle and cross-domain qualification open; coordinate Radar | Pending |
| Files | B | Review/open | Pending |
| Catalog | C | FE-CAT-001/002 saved; FE-CAT-003 item lifecycle typed 409 candidate, reviewed command contracts and HTTP no-effect evidence source; exact-SHA execution pending | [RM-FAS-CATALOG-R1](RM-FAS-CATALOG-R1.md) — NEEDS_REWORK |
| Storefront | C | PublicStorefrontController AUDITED (2/2); StorefrontManagementController AUDITED (5/5); Offer 0/16; 7/23 accepted operations; integrated CI GREEN at 229927bb | [First acceptance](RM-FAS-STOREFRONT-FIRST-ACCEPTANCE.md); [Second acceptance](RM-FAS-STOREFRONT-SECOND-ACCEPTANCE.md) — PARTIAL / QUALIFICATION_PENDING |
| FX | C | FE-FX-001 recovery saved; FE-FX-002 typed governance conflict repair; 6 existing governance contracts documented; execution pending | [RM-FAS-FX-R1](RM-FAS-FX-R1.md) — NEEDS_REWORK |
| Sales | D | FE-SAL-001 order lifecycle conflict candidate; existing native QR journey extends ordinary confirm/cancel/fulfill denial and independent no-effect proof; execution pending | [RM-FAS-SALES-R1](RM-FAS-SALES-R1.md) — NEEDS_REWORK |
| Inventory | D | FE-INV-001/002 repair saved; 14 existing operations now documented, MVC parity and terminal recovery test source extended; exact-SHA execution pending | [FINAL checkpoint — QUALIFICATION_PENDING](RM-FAS-INVENTORY-R1.md) |
| Buyer | E | Review/open | Pending |
| QR | E | Review/open; coordinate Storefront and Sales | Pending |
| Picking | E | Review/open | Pending |
| Handover | E | Review/open | Pending |
| Returns | E | Review/open | Pending |
| Intelligence | F | Review/open | Pending |
| Radar | F | FE-RAD-001..004 repair saved; 16 reviewed contracts; runtime parity test source; exact-SHA and manual R0.1C3 performance pending; [module report](RM-FAS-RADAR-R1.md) | QUALIFICATION_PENDING — no verified promotion |
| Reporting | F | Review/open | Pending |
| Scheduler | F | Owner journey qualification open | Pending |
| EVT | G | Owner journey qualification open | Pending |
| Notifications | G | Owner journey qualification open | Pending |
| Audit | H | Review/open | Pending |
| Cross-domain | H | Integrated qualification open | Pending |
| Finance | I | Verify approved boundary; post-MVP capabilities excluded | Pending scope disposition |
| Marketing | I | Verify approved boundary; post-MVP capabilities excluded | Pending scope disposition |
| Subscription | I | Verify approved boundary; post-MVP capabilities excluded | Pending scope disposition |

Initial checkpoint descriptions are taken from existing FAS reports and dispatch policy, not new findings or live CI status. Do not infer AUDITED, a confirmed defect or complete inventory from these entries. Replace each checkpoint with its own exact-SHA evidence and final report link as work progresses.

## 3. Reopened / superseded audit history

| Module | Controller / operation | Prior accepted SHA / evidence | Reopen SHA and reason | Affected dependency / scope | Current disposition |
|---|---|---|---|---|---|

## 4. Required module final report

Create or update a module-specific report in docs/reviews/ and link it in section 2. Include:
- approved scope and explicit exclusions; pinned SHA and current admission state;
- all applicable controller/route identities, denominator and per-route/per-controller status; internal-only services use owner journeys;
- BSR/approved-extension scenario IDs and actual end-to-end test methods, independent PostgreSQL evidence and applicable negative/replay/concurrency/recovery;
- finding IDs, fixes, commits, residual risks and blocked dependencies;
- workflow run/job/attempt links and evidence artifact references/checksums, test execution counts including failures/errors/skips, explicit not-run cases;
- conclusion: AUDITED / QUALIFICATION_PENDING / NEEDS_REWORK / BLOCKED / OUT_OF_SCOPE, frontend readiness and separate production admission.

Status rules: NOT_AUDITED = no complete source review; SOURCE_REVIEWED = review only; NEEDS_REWORK = unresolved confirmed deficiency (including saved candidate awaiting its required proof); QUALIFICATION_PENDING = progress label for unverified execution, not an AUDITED substitute; AUDITED = derived accepted execution and complete applicable closure; BLOCKED = explicit blocker; OUT_OF_SCOPE = excluded by approved boundary. Module closure is not inferred from controller count alone.

## 5. Parallel update protocol

Read latest register and HEAD before writing. Update only your module's rows; never remove another module's evidence. For changed audit scope move prior accepted evidence into historical/reopened disposition instead of erasing it. Use non-force expected-SHA branch update. A conflict requires a fresh read and merge of intended changes. Do not change this registry to claim execution you did not verify. Do not use registry-only commits to bypass exact-SHA qualification.

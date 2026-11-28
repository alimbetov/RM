# RM-SFC-R1 — Scenario-driven Functional Completion & Documentation Alignment

**Дата:** 2026-11-28. **Branch:** base_dev. **Reviewed source:** `17324dfd5a5a1fe32dd60f9ec60806cec3e4616c`.  
**Status:** DOCUMENTATION ALIGNMENT / INITIAL STRUCTURED INDEX / SEMANTIC REVIEW OPEN / PRODUCTION HOLD.

## 1. Цель и приоритет нормативов
Полная реализация всех утверждённых пользовательских сценариев RM с согласованными сервисными контрактами, данными, полномочиями, транзакциями и квалификацией. Раздельно оценивать полный roadmap, текущий MVP и qualification. Не расширять MVP молча.

Приоритет: [Platform Standard R2](../architecture/RM-PLATFORM-STANDARD-R2.md) → [MVP Freeze и явные CR](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md) → утверждённые domain DEC/spec → действующие BSR/IE/Reporting/FX/Radar планы → SFC как индекс. При конфликте сохранять строгую безопасность, записывать DECISION_REQUIRED. Не менять исторические CI-input JSON для косметического GREEN.

## 2. Управляющие реестры
- [Master Registry](RM-USER-SCENARIO-MASTER-REGISTRY-v1.json): 383 записей из 7 структурированных источников. Это не число уникальных пользовательских сценариев; BSR совпадающие IDs связаны, межсемейные aliases и варианты ещё проверить.
- [Service Capability Matrix](RM-SERVICE-CAPABILITY-MATRIX-v1.json): 321 Java-файлов, 102 Service-suffix классов, 147 тестовых файлов. Source presence не доказательство поведения.
- [Gap Register](RM-FUNCTIONAL-GAP-REGISTER-v1.json): 12 начальных пунктов сверки, не доказанные дефекты.
- Evidence сохраняется в существующих BSR, R3, UR, IE, Exact-SHA, PG Surefire и real-infrastructure артефактах. Не создавать второй release gate.

R3/R4 75/46/29, CRM 99, CRM-U 12, CORE 54+2, BSR 64, B5 112 — разные исторические знаменатели. TASKS source реализован в части функций, но старый PLANNED не меняется без проверки точных требований и evidence. CRM-U08 требует проверенной связи. FX_AUTO PARKED описывает scope, а не отсутствие кода. Документальный статус, реализация и admission различаются.

## 3. Контракт сценария и модель статусов
Идентичность: source namespace + ID + variant; ссылка на исходную версию. Для каждого сценария: actor, tenant, grants, target owner, предусловия, inputs, expected decision/state delta, запрещённые side effects; для каждого шага — owner aggregate, Java class/method/DTO, tables/constraints, transaction, idempotency key, event/receipt, independent oracle, test suite/method, artifact/run/job, actual SHA/result.

Независимые оси:
- Scope: CORE_MVP / APPROVED_EXTENSION / POST_MVP / DECISION_REQUIRED.
- Contract: INVENTORIED / REVIEWED / APPROVED / CONFLICT.
- Implementation: MISSING / PARTIAL / IMPLEMENTED_REVIEWED.
- Evidence: NOT_RUN / SUPPORTING_PARTIAL / PASS_AT_SHA / FAIL / BLOCKED / justified N/A.
- Admission: HOLD / SERVICE_QUALIFIED / G2 external / G3 pilot / G4 production по действующим gates.

Все применимые positive/negative/concurrency/recovery варианты обязательны. QUALIFIED только по реальному exact-SHA evidence; наличие теста, старый PASS или doc-only commit не переносит допуск.

## 4. План без дублирования существующих работ
| Этап | Результат |
|---|---|
| SFC-R1.0 | Полный JSON/Markdown inventory, aliases, scope, противоречия |
| SFC-R1.1 | Method-level capability mapping, роли U0..U12, permissions, persistence |
| SFC-R1.2 | Diff-first gap analysis: missing behavior vs evidence vs stale docs vs decision |
| SFC-R1.3 | Минимальное исправление подтверждённых разрывов в разрешённом scope |
| SFC-R1.4 | Horizontal integration, owner boundaries and durable recovery |
| SFC-R1.5 | Independent mathematical qualification: distinct, currency, period, completeness, no false zero |
| SFC-R1.6 | Tenant isolation, IAM/PII, concurrent/multi-pod and performance |
| SFC-R1.7 | Executable PostgreSQL user journeys and G1–G4 as applicable |
| SFC-R1.8 | Backend functional freeze for accepted scope, stable API contracts |

Использовать существующий [12-pass protocol](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md) и BSR. Пакеты P1 IAM/KMS/ORG/GEO/Audit; P2 CRM/Catalog/Files/Tasks; P3 Sales/Inventory/Storefront/QR; P4 FX/Intelligence/Radar/Reporting; P5 approved EVT-01; P6 Finance/Marketing/Subscription. Это группировка для сверки, не новый release gate и не замена IE DAG. P6 не входит автоматически в текущий MVP.

Сохранить текущий приоритет **P4.1A.5-Q → P4.2 после GREEN**. Scheduler P1–P8, Radar R0.1, exact-SHA и mandatory regression остаются обязательными в применимом scope. Не активировать FX_AUTO, внешние рассылки, TASK SLA, Radar R0.2+, ML или P6 без применимого CR. PostgreSQL Outbox first; Redis deferred. Не менять main, applied migrations, gates или создавать ветки.

## 5. Definition of Done
100% утверждённых сценариев выбранного scope имеют reviewed contract; 100% обязательных вариантов реализованы и квалифицированы; 0 P0/обязательных gaps и unauthorized side effects; independent mathematical oracle где применимо; existing Exact-SHA GREEN. Отдельно coverage=implemented/approved и qualification=qualified/approved. Неопределённый знаменатель = NOT_MEASURED. Не использовать экспертные баллы вместо исполнения.

## 6. Граница обновления и следующий шаг
Первичный индекс структурированных источников создан. Очередь остальных Markdown/JSON документов (118) не означает их полную семантическую проверку. Другие design branches, method bodies, actual CI artifacts и external integrations не исчерпывающе проверены. Следующий шаг SFC-R1.0 semantic reconciliation; затем SFC-R1.1 method mapping. Ни одного нового PASS, изменений бизнес-кода, CI policy или production admission.


## Reporting lifecycle alignment (2026-11-28)
See [RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md](RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md). Preserve P4.1A.5-Q → P4.2; P4.1B is a planning alias only. RP-J design IDs require existing scenario mapping, no registry denominator or qualification changes.


## SFC-R1.0B.1 — fixed-SHA inventory and initial semantic reconciliation
Snapshot 0cae504294a810363dd8396bd164d314b8c51c77: 298 tracked Markdown/JSON documents under docs/, 12 selected contract reviews, 286 pending semantic review. [Document inventory](RM-SFC-DOCUMENT-INVENTORY-v1.json) binds each path to blob SHA; [normative conflict register](RM-SFC-NORMATIVE-CONFLICT-REGISTER-v1.json) records six findings. The old 118-document queue is a historical subset; 383 scenario records are not a unique requirements denominator. No claim of exhaustive semantic extraction. Preserve P4.1A.5-Q → P4.2 after actual GREEN; Radar F2H deferred until measured need and explicit CR; no runtime/CI changes. Next: SFC-R1.0B.2 section-level requirement extraction, aliases and scope crosswalk, prioritizing P4 without delaying it.


## SFC-R1.0B.2A — initial requirements extraction and scope crosswalk
[Requirements crosswalk](RM-SFC-REQUIREMENTS-CROSSWALK-v1.json) on 1eb27b97cbdd00ccfe5751ea48b9bba3b996bfa5 extracts 35 grouped requirements from selected normative sections, preserves all 383 source scenario records, proposes related links for 76 records; 307 unmapped. No alias equivalence or unique requirement denominator claimed. Scope classifications apply to extracted groups only, not entire related scenarios. Reporting P4.1A.5-Q → P4.2 after GREEN; reporting CR trace remains open, no new scope. F2H deferred. Next B.2B: section-level extraction across remaining documents and semantic alias/variant adjudication; no gate change.


## SFC-R1.0B.2B.1 — source obligations, semantic identity and P4 section extraction
[Atomic requirements register](RM-SFC-ATOMIC-REQUIREMENTS-v1.json), reviewed a464b0694dd471345f873b0cfcb9a31a238b3833: 85 obligation records (56 CORE/TASK source scenarios and 29 selected MIC/Radar/Reporting section obligations), 36 explicit same-source identity matches, 112 B5 source variants with expected behavior and missing evidence preserved. No cross-family equivalence or new unique denominator. Mandatory variant and method qualification remain OPEN. Reporting P4.1A.5-Q → P4.2 after GREEN; F2H deferred. Next: CRM/R3/DUAL/BSR overlay semantic extraction and variant adjudication. No runtime, migration, CI or admission change.


## SFC-R1.0B.2B.2 — CRM/IAM/ORG journey crosswalk
[CRM journey crosswalk](RM-SFC-CRM-JOURNEY-CROSSWALK-v1.json), reviewed dd65bb44c6fd27d09083555e132fd484be25511a: 99 source simulations, 12 journeys, 45 related R3 requirements, 11 operation groups, 23 explicit journey-to-R3 source references and six reconciliation findings. Candidate variants and semantic links need owner method/SQL review; zero merged IDs or new PASS. Preserve scope and regression, Reporting priority, Radar F2H deferred. Next B.2B.3 commerce/inventory/QR and remaining domain sections. No runtime/CI change.


## SFC-R1.0B.2B.3 — commercial semantic crosswalk
[Commerce crosswalk](RM-SFC-COMMERCE-CROSSWALK-v1.json), reviewed f784f6f59a2b9adbc62b2fc33e8322d6a1f0b3e1: {"qrRules":50,"coreScenarios":37,"r3":26,"dual":12,"sectionObligations":9,"findings":6,"variantFamilies":8}. Preserve draft status, explicit owner scope, physical versus financial effects, one order engine and canonical fact identity. Candidate links not equivalence; no new PASS. Reporting P4.1A.5-Q → P4.2 after GREEN, F2H deferred. Next B.2B.4 FX/Intelligence/EVT/Scheduler. No runtime or CI change.


## SFC-R1.0B.2B.4 — FX / Intelligence / EVT / Scheduler semantic and mathematical crosswalk
[Crosswalk](RM-SFC-ANALYTICS-FX-EVT-CROSSWALK-v1.json), reviewed 9fa5bd9b34ac4b2900527b0fc48fbdf7c3c6cd8d: {"fxRequirements":24,"fxVariants":80,"fxSourceLinks":108,"schedulerPackages":8,"sectionObligations":26,"findings":8}. FX 24 requirements and 80 proposed cases preserve declared trace links; scheduler P1–P8 existing acceptance not modified; selected sections of MIC-R2/B4/B5/EVT/Reporting extracted. No new qualification, runtime, scope or CI change. Reporting P4.1A.5-Q → P4.2 after GREEN; F2H deferred. Next B.2B.5 remaining domains and canonical closure; full semantic document coverage still open.


## Reporting FC-R1.0A (2026-11-28)
[Report inventory and source audit](RM-REPORTING-FC-R1.0.md), [registry](RM-REPORTING-FC-REGISTER-v1.json): all 383 index records and 85 atoms screened, with commerce and FX/Scheduler/EVT crosswalk candidates; 12 design templates, 9 bounded bindings, 3 gated diagnostic files, 12 operational candidates. No new denominator, approval, N/A or PASS. P4.1A.5-Q → P4.2 after GREEN; C02/C06 OPEN; controllers STOP until service freeze. Next FC-R1.0B semantic scope/artifact adjudication.


## SFC-R1.0B.2B.5 — consolidated canonical index and remaining domains
[Canonical index](RM-SFC-CANONICAL-INDEX-v1.json) preserves 383 master IDs, all 75 R3 requirements, 373 IDs linked to prior registers/R3 and 10 remaining source reviews without claimed equivalence, 24 selected remaining-domain obligations and five findings. Source snapshot 3de88d8bd6eb5dbf97b7e225ae72c9a58725da51 has 307 Markdown/JSON documents including parallel Reporting FC. No unique atomic denominator or complete section-level semantic coverage. I18N count corrected; legacy RustFS runbook scope clarified. Full R1.1 admission HOLD until B.2B.5-Q closes section/variant/scope gaps. Reporting P4.1A.5-Q -> P4.2 after GREEN independent; Radar F2H deferred. No runtime, migrations or CI changes.


## SFC-R1.0B.2B.5-Q — structural closure and bounded method-review baseline
Reviewed 88caefe1a72013801b4c6984d7b0a6dc84d61c2e. Existing [canonical index](RM-SFC-CANONICAL-INDEX-v1.json) updated in place. All 383 keys, 437 source selectors across seven sources, 36 explicit source-identity aliases and 797 prior registry links validated; 16 related/source-declared links added for the remaining ten IDs (no inferred equivalence). Base BSR source denominator 59 REQUIRED_FOR_MVP / 64 total (2 regression, 3 historical POST_MVP); preserve two BUS-TASK addendum variants. 308-doc tree snapshot, three changed blobs and one added registry relative to the prior snapshot; path coverage not section coverage. Full semantic and unique atomic denominator NOT_MEASURED; global SFC-R1.1 admission HOLD. The 59 explicit BSR cases are ready for bounded method review without claiming global closure. Reconcile outstanding sections and scope/variant decisions in existing index, not new layers. Reporting C02/C06 OPEN; P4.1A.5-Q -> P4.2 after actual GREEN independent. Radar F2H deferred, FX_AUTO/external sends/P6 not activated. No runtime, migration, CI or release-policy changes.


## SFC-R1.1A.1 — bounded BSR method review started: IAM onboarding (2026-11-28)
**Reviewed source:** `8e6aceb559466e5778f88210a509ee594535750a`. **Status:** BOUNDED SOURCE REVIEW PARTIAL / QUALIFICATION NOT RUN / GLOBAL SEMANTIC AND PRODUCTION HOLD.
Use the existing [Service Capability Matrix](RM-SERVICE-CAPABILITY-MATRIX-v1.json), `boundedMethodReview` section (matrix commit `8b4b41f8ba71a894ed115728091ecbd5148cac88`), for method anchors, source blob hashes and findings. No new registry. Existing inventory baseline and historical BSR CI inputs unchanged. Existing 12-pass protocol remains authoritative for full domain closure.

| Measure | Actual |
|---|---:|
| Explicit required base BSR scenarios | 59 |
| Scenarios with resolvable static owner-group references | 59 |
| Historical candidate test anchors | 114 across 57 scenarios |
| Missing candidate test mappings | 2: CORE-XD-04/05 |
| Scenarios with partial body-level review this increment | 2 (CORE-IAM-01/02) |
| Remaining body-review queue | 57 |
| Full 12-pass scenarios / new exact-SHA PASS | 0 / 0 |

The counts describe static mappings, not unique tests, complete behavior or execution. No denominator change. BUS-TASK addendum variants preserved separately.

### First source-level results
| Scenario | Verified source behavior | Open evidence/contract |
|---|---|---|
| CORE-IAM-01 | OidcJwtConfiguration.configureValidation → OidcActorResolver.resolve → EmailIdentityService.requestInitialVerification/verifyRegistration → SelfServiceTenantOnboardingService.createFirstTenant/selectTenant → MyAccessService.myTenants. VerifiedActor enforces expiry; user row FOR UPDATE; current verified email; sole membership check under lock; exact tenant-key/payload/active owner replay; one @Transactional command inserts org, workspace, membership, enforced RBAC config and TENANT_PROVISIONED. No automatic CRM_READ. | Independent five-table delta/orphan oracle, physical constraints, all competing writers, fault injection, signed replay/restart and cross-principal same-key contention remain open. |
| CORE-IAM-02 | JWT issuer/audience/purpose/expiry, HUMAN active linked principal; unverified/suspended denied before inserts; foreign key owner/payload mismatch denied; selection membership-scoped with fresh account check. | Existing negative tests assert workspace/event counts, not independent complete owner deltas; combined signed negative matrix, read-vs-revocation/organization status semantics and actual PostgreSQL evidence remain open. |

**Semantic reconciliation:** the historical BSR openRequirement for signed onboarding must not be interpreted as missing implementation. Existing `R4LocalJwksIntegrationQualificationTest.localJwksFetchVerifiesSignatureIssuerAudienceExpirySubjectAndRejectsForeignKey` (lines 63–130 at reviewed SHA) already feeds a locally cryptographically signed access token through the resolver, registration proof, actual tenant creation and selection. `R4FirstTenantOnboardingQualificationTest` (66–164) contains separate replay, denied requests, inactive prior membership and concurrent first-tenant cases using a package-local actor fixture. Local JWKS is not external IdP/HTTPS/email qualification. Remaining gap is complete combined oracle, negative/replay/recovery variants and execution, not absence of the route. Canonical generic REVIEW_REQUIRED scope is reconciled for these two explicit base BSR IDs as CORE_MVP for this bounded audit only; no alias merge or global scope decision.

**12-pass state:** passes 01/02/04/05/06/08/09 reviewed in part on selected bodies; physical schema, full settings/consumer review, contention/recovery, legal/retention applicability and final acceptance remain open. No confirmed runtime defect from this slice; do not change implementation speculatively. Verify all relevant membership/account/email writers and FK/unique constraints before claiming concurrency closure. CORE-XD-04/05 lack historical candidate tests, not proof of missing implementation.

**Next:** finish IAM-01/02 schema/writer/independent oracle review and minimally strengthen existing tests if required, then IAM-03/04/05/06 (invite/grant, revoke vs confirm, suspend/delete vs checkout/link, warehouse revoke vs pick/handover). Keep 59-case queue and global section/variant adjudication in existing documents. No controller, runtime, migration, CI policy or admission change. Reporting P4.1A.5-Q → P4.2 after actual GREEN independent; Radar F2H deferred. Tests not executed in this increment.


## SFC-R1.1A.2 — IAM persistence, transaction and evidence hardening (2026-11-28)
**Reviewed source:** `53926594c18489e7d95b710a2f777a2eb71cd307`. **Status:** PARTIAL SOURCE REVIEW / TEST SOURCE ADDED / NOT RUN / GLOBAL HOLD. Test commit `91875ccdd972a0d48e15bf063960042179c98c70`; [existing capability matrix](RM-SERVICE-CAPABILITY-MATRIX-v1.json) increment at `5fb50ffe3216856f4ed7f2ff87366d1796762759`. 59 required BSR unchanged; six partially body-reviewed, 53 pending, zero full 12-pass or new qualified. No new documents or branches.

### Persistence and transaction review (CORE-IAM-01/02)
The master Liquibase source `src/main/resources/db/changelog/db.changelog-master.sql` (blob `b313831228d1f482d8b8cf80219fa95bb0b6f655`) establishes: 0008 (lines 140–210) workspace PK and UNIQUE organization_id, workspace-kind check, organization/account FKs, membership UNIQUE(organization_id,user_id), status/role checks; RBAC (1309–1379) tenant PK/FK for config, composite role/grant/event keys and PG immutable RBAC history trigger. These are source DDL, not live pg_catalog evidence. No global UNIQUE(user_id) on membership: first-tenant eligibility is a service invariant, multiple memberships remain legitimate. Importantly, PG changeset 0223 (8300–8320) installs workspace INSERT trigger creating one inactive `crm.int_native_booked_capture` guard row; onboarding has six persisted effects on PostgreSQL, not only five explicit IAM inserts. All must roll back together.

Selected competing writers: PlatformTenantBootstrapService.provision locks target account; GlobalAccountStatusService and GlobalAccountDeletionService lock target account before active-owner check; ownership transfer acceptance and emergency recovery lock successor account then workspace. TenantMemberEnrollmentService.invite locks owner then workspace, reads target active status without explicit target lock and inserts membership (FK locking must be considered); accept locks target then workspace. No exhaustive admin/import/direct SQL writer scan. Review invitation-vs-first-tenant ordering and implicit FK locks in PG; no speculative DDL/lock change. Current first-tenant count includes INVITED/inactive memberships; clarify whether intended. Platform admin provision does not check CURRENT verified email despite its comment; treat as distinct privileged contract and review applicability, not a confirmed onboarding bypass. No scope expansion.

Existing `R4FirstTenantOnboardingQualificationTest` strengthened with three tests: independent fixture-scoped SQL footprint with replay and denied foreign/unverified/suspended requests; ambient transaction rollback after successful service invocation plus exact retry; two verified principals competing for one tenant key with winner and no loser membership/orphan organization. Oracle checks five explicit tables, PG native capture guard, joined owner/tenant/status/event values, zero role assignments. H2 skips PG-only guard. Ambient rollback is not mid-command fault injection or JVM crash. Shared-key race accepts SecurityException or DataIntegrityViolationException with exact persisted winner; no API error contract change. These tests use existing package-local actor fixture and are NOT_RUN; signed negative/replay/restart, physical constraint probes, mid-command failure and full writer matrix remain pending.

### IAM-03–06 first bounded source review
| Scenario | Source findings | Still open |
|---|---|---|
| IAM-03 | TenantMemberEnrollmentService.invite/accept; VerifiedTenantRoleCommands → TenantRoleService.grant/assign: owner/workspace lock, enforced RBAC, INVITED→ACTIVE CAS, tenant role/grant keys, no self-assignment. | Combined signed invite/accept/grants/business command, target account race, AB-grants, test bodies and execution. |
| IAM-04 | TenantRoleService.revoke/unassign exclusive workspace lock vs TenantAuthorization.requireForCommand shared command fence; SalesInventoryCommandService.confirm checks two grants, locks order, reserves and appends event in one transaction. | Actual membership suspend writers, both commit orders for revoke and suspend, signed route and independent stock/status/event deltas. |
| IAM-05 | GlobalAccountStatusService / GlobalAccountDeletionService target account locks; CrmBuyerLinkService.confirm/orderHistory buyer account lock, dual seller grants, tenant predicates; PublishedQrCheckoutService denies legacy email-first and delegates verified checkout. AutoOrderService buyer lock anchor found. | Full checkout body, cross-domain lock graph, delete-vs-read/checkout evidence and signed combined variants. |
| IAM-06 | WarehouseStaffScopeService.assign/revoke/requireAssigned scopes by tenant+warehouse+actor; location then scope lock; SalesPickupHandoverService.preview/complete checks grants and scope before receipt replay. SalesOrderPreparationService.confirmPicked has scope anchor. | Full pick body and both commit-order test bodies, A/B scope parity and actual PG evidence. |

Candidate existing tests identified in UserRoleMatrixR31QualificationTest, PublishedQrCheckoutQualificationTest, CrmBuyerLinkQualificationTest and QrWarehouseHandoverQualificationTest; not counted as new PASS. No confirmed runtime defect fixed; no production Java, migration, CI policy or release gate changes. Keep P4.1A.5-Q → P4.2 independent and global semantic closure HOLD. **Next:** run the existing H2/PG qualification on actual SHA; resolve IAM-01/02 remaining evidence, then complete IAM-03–06 selected bodies/writers and negative/concurrency oracle. Reuse existing tests and documents; no new controller or scope.


## SFC-R1.1A.2-Q — IAM PostgreSQL qualification preparation and evidence reconciliation (2026-11-28)
**Reviewed source:** `097e80db5492d0dc4deee2264d60f55842a1125a`. **Status:** EXECUTION BLOCKED / SOURCE AND TEST IMPROVEMENTS COMMITTED / NO NEW PASS / HOLD. Existing [capability matrix](RM-SERVICE-CAPABILITY-MATRIX-v1.json) records this increment. The connector returned empty combined status and PR-only workflow runs; neither establishes push Actions outcome. Local GitHub DNS access failed; Maven, PostgreSQL and Docker are unavailable in this execution environment. No tests executed or observed as passing in this increment.

### Concrete correction and additional tests
- `3821597b91d30eda4e4e893df6128b467c274849`: existing `.github/workflows/rm-manual-module-tests.yml` listed R4-W0.1 in dispatch options but PostgreSQL selector rejected it. Added the same four suites as H2. Diagnostic selector fix only; no new workflow or mandatory gate change.
- `7521aaf80f743bd6c5aab64c7c849e81c2b635ba`: existing `R4FirstTenantOnboardingQualificationTest` adds `signedOnboardingDenialsAndReplayPreserveIndependentFootprint` using existing JourneySignedActorFixture and VerifiedBuyerEmailFixture, five invalid JWT cases, foreign/unverified/suspended denial and fresh signed replay; `postgresProvisioningConstraintsAndCaptureTriggerAreInstalledAndValidated` checks validated named constraints, workspace organization uniqueness, capture PK/FK and enabled triggers in pg_catalog. H2 explicitly skips PG-only test. Signed suspension fixture uses direct SQL, not admin service. Tests NOT_RUN; no restart, physical constraint fault injection or external IdP claims.
- `4c9ec98e5d6f0249a3dd4978f59e67ca78d79d04`: existing `SalesInventoryRbacQualificationTest.postgresSalesConfirmationFencesActualMembershipSuspension` uses actual TenantAccessStatusService.suspendMember, signed actors, PgCommitOrderEvidence both commit orders and independent stock/order/event/membership oracles, then denied replay. NOT_RUN.

### Existing evidence source re-evaluation
| Scenario | Source confirmed (not current execution) | Remaining |
|---|---|---|
| IAM-01/02 | Signed combined footprint and catalog test added; original 3 footprint/rollback/race tests preserved. | All five new onboarding tests executed, physical constraint probes, mid-command failure, restart/replay and writer race. |
| IAM-03 | BusMvpServiceJourneyQualificationTest already uses signed fixture (81–84) through invite/accept/role/command (150–205). UserRoleMatrixR31QualificationTest 168–187 checks A/B isolation with seeded second membership. | Combined signed AB journey and actual execution. |
| IAM-04 | TenantAccessStatusService locks owner then workspace for suspend; restore accounts in UUID order then workspace; membership CAS and audit. Existing signed grant-revoke × confirm test at 582–617 observes actual pg_blocking_pids, ledger and replay. New real member-suspension × confirm test. | Execute both variants and review remaining writer interactions. |
| IAM-05 | AutoOrderService checkout stripe → buyer account SHARE → current verified email UPDATE → seller workspace; existing PublishedQrCheckoutQualificationTest 331–390 exercises actual suspend/delete vs checkout four orderings and SQL deltas. | Current execution and full cross-domain read/deletion lock graph. |
| IAM-06 | SalesOrderPreparationService 51–145 checks grants/order/scope before replay; existing QrWarehouseHandoverQualificationTest 801–830 invokes signed both-order pick helper and receipt/stock oracle. | Current execution, all handover/scope variants. |

Invitation writer retains possible lock inversion: invite owner/workspace → membership INSERT implicit target-account FK lock versus accept target account FOR UPDATE → workspace. This is a source-level risk, not an observed deadlock; reproduce with deterministic PostgreSQL schedule and inspect other account/workspace writers before changing shared lock policy. Prior TCRUD-04 normative review defines privileged provisioning as ACTIVE OIDC-linked owner, distinct from verified-email self-service; the comment discrepancy is not an established policy bypass. No production Java or migration changes.

**Execution path:** existing RM Domain Security and PostgreSQL Qualification (kms-r1-qualification.yml) runs full H2 and PostgreSQL 17 verify and uploads kms-postgres-surefire; diagnostic RM Module JUnit - H2 and PostgreSQL now has R4-W0.1 parity. No dispatch tool available; push status not observed. Require actual final SHA run/job URLs, XML test names, fail/skip counts (no PG mandatory skips), catalog output and commit-order evidence. Keep 59 baseline, six partial/53 pending, zero newly qualified. Do not enter ORG until IAM qualification is closed. P4.1A.5-Q remains independent; no global semantic/admission promotion.


## SFC-R1.1A.2-Q.1 — invitation lock graph correction (2026-11-28)
**Reviewed SHA:** `5d224cb98d397335bf97fcece1e2bf9a1947d3ec`. **Status:** SOURCE FIX COMMITTED / PG EXECUTION BLOCKED / IAM HOLD.
- Source-level inversion confirmed: invite holds owner and workspace UPDATE before membership INSERT (implicit employee FK KEY SHARE); accept holds employee UPDATE before workspace. A feasible wait cycle exists; no actual database deadlock observed.
- `e587373ed6f039504972d36b5facc94d5dbc6a7b`: invite acquires both account rows in Java UUID order before the existing owner/workspace authorization, consistent with restoreMember; rechecks actor expiry and active linked target. No schema, role or first-tenant eligibility change. This removes the identified local inversion, not proof of global deadlock freedom.
- `520f26a98b341800a57c87d09c8a973becd95d99`: existing IamUserOnboardingProcessQualificationTest adds postgresInviteWaitsForEmployeeBeforeWorkspaceAndAcceptCanProceed. Signed actors; employee row held in independent transaction; pg_blocking_pids proves invite waits; independent workspace FOR UPDATE NOWAIT must succeed; premature accept denied; invite commits, accept and replay succeed; exactly one MEMBER_INVITED and MEMBER_JOINED, one ACTIVE membership and no implicit CRM grant. PG-only, NOT_RUN.
- Remaining: reverse committed ordering, invite vs first-tenant and suspend/delete, full writer inventory including privileged admin guard, existing IAM-01–06 tests, physical catalog and exact-SHA evidence. No broad lock policy rewrite or new domain.
- Execution checked again: Java 21 installed locally, Maven/PostgreSQL/Docker absent; git ls-remote fails DNS for github.com. Connector returns no PR workflow runs or combined statuses for reviewed SHA, which does not establish push workflow outcome. No dispatch capability or actual run/job evidence obtained. Existing R4-W0.1 PG diagnostic and mandatory Domain Security PostgreSQL workflow remain execution path.
- Matrix updated at `a817063dba9bc9a954f819ccbe1f4b77c03d8159`. Denominator 59 unchanged; six partial, 53 pending, zero full 12-pass / new qualified. Do not transition to ORG. No new files, branches, migrations or CI gates.

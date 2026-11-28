# RM-SFC-IAM-R1 — IAM — идентификация и управление доступом

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Частично проверены 6/6; 0/6 квалифицированы в SFC. Production lock-order fix committed; новые 7 тестов NOT_RUN.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Первый tenant, verified identity, приглашение и принятие, RBAC, account lifecycle, warehouse scope.

## 2. Нормативы и исходные данные
- [RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md](RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md)
- [RM-SEC-R1.1-TENANT-RBAC.md](RM-SEC-R1.1-TENANT-RBAC.md)
- [RM-IAM-PII-R2.5-GLOBAL-PROFILE-EMAIL-VERIFICATION.md](RM-IAM-PII-R2.5-GLOBAL-PROFILE-EMAIL-VERIFICATION.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сначала закрыть уже внесённое исправление invite × accept; прогнать существующие тесты и завершить invite × first tenant/suspend/delete, A/B/AB, rollback и общий граф writers. Внешний IdP/email — отдельный внешний допуск.

### Обязательные базовые BSR (6)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-IAM-01 | Verified account provisions exactly one first organization tenant | Signed access token → resolver → onboarding; restart/replay и независимый подсчёт org/member/orphan. |
| CORE-IAM-02 | Unverified suspended or foreign principal cannot provision or select tenant | Отказы onboarding и JWT пока в разных тестах; проверить все owner-дельты. |
| CORE-IAM-03 | Active tenant staff obtains only explicit functional grants | Связать invite/accept/grants и бизнес-команду с signed identity и AB-grants в одном варианте. |
| CORE-IAM-04 | Active employee/order → revoke and confirm A→B/B→A → committed authorized winner only | Текущая привязка проверяет STOREFRONT после SQL suspension, а не оба порядка revoke × confirm; дополнить verified SALES маршрут. |
| CORE-IAM-05 | Linked buyer → suspend/delete races link read/checkout → no post-revoke new access, retain permitted immutable evidence | Старая привязка к складу не относится к блокировке покупателя; раздельно checkout/link/read и retention. |
| CORE-IAM-06 | Warehouse A grant only → attempt B; revoke × pick/handover both orders → scope enforced | Старая привязка к общим grants не доказывает warehouse scope; отдельно оба порядка pick × revoke. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Текущий итог и ближайшие действия

| Что сделано | Что осталось |
|---|---|
| Исправлена локальная инверсия account/workspace в invite (e587373e) | Actual PG, reverse commit ordering, invite × first tenant/suspend/delete, полный writer graph |
| Добавлены семь тестов (footprint, rollback, collision, signed, catalog, suspend × SALES, invite lock) | Фактический запуск, доказательства exact SHA, исправление подтверждённых ошибок |
| Исправлен диагностический PostgreSQL selector R4-W0.1 | Получить run/job/XML artifacts и обязательные gates |

Не вводить новый функционал IAM без подтверждённого разрыва. До закрытия IAM не объявлять CORE-ORG допущенным. Глобальный Production HOLD.

## 5. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## История перенесённых работ

Исторические записи перенесены дословно из [исходного ТЗ на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Статусы относятся к указанному в каждой записи моменту; актуальный статус находится в начале этого файла.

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

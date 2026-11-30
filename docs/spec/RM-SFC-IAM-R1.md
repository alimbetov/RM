# RM-SFC-IAM-R1 — IAM — идентификация и управление доступом

> **Актуализация согласованности IAM — R1.9 (2026-11-30).** [Единые правила и открытые решения, §17](RM-IAM-API-R1-NATIVE-AUTH-REFERENCE-CONTROLLERS.md#17-r19--междокументное-согласование-iam-2026-11-30). Согласование Native IAM R1.9 не меняет знаменатель: CORE-IAM-01..06 являются шестью каноническими SFC-сценариями; U01..44 — группы API/service journeys, не 44 новых CORE. BSR registry остаётся единственным реестром verdict; исторический NOT_RUN/partial не заменять автоматически результатом одного CI. Для Native доказать соответствующий trusted admission и session fence, для OIDC — существующий OIDC admission; внешняя доставка, MFA для privileged, security review и least privilege остаются независимыми gates. Результат 0265: 8/8 diagnostics, 11/11 PII, backup/restore, H2, PG integration и CRM upgrade PASS на a8f6663c; A1a остаётся OPEN (writer/caller graph, полноценный 0264→0265 clean/corrupt upgrade + rollback, canonical assertion/artifact review, exact SHA). Порядок: recovery → A1a closure → A1b/A1c → service A2 → A3/A4/A5 → A6; проектирование допустимо при HOLD, расширение runtime — нет. Исторические статусы и результаты ниже сохраняются как evidence на исходных SHA; новый runtime/production допуск не предоставляется.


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

## R1.1A — модульный аудит M0–M10 и накопительный результат A1–A6 (2026-11-28)

Reviewed SHA `14105339fe27d9b9ae91ffb01f795f63db2a967b`; [COMMON](RM-SFC-COMMON-R1.md). 321 main Java / 147 test Java в текущем tree; прежнее 102 Service-suffix — исторический count. Относительно 8e6aceb5 изменены production invite, три test files (7 новых методов) и diagnostic selector; только миграция документации относительно 78c60ff7 является docs-only. Новые статусы: PASS/FAIL/NOT PROVEN/GAP. Не менять прежние записи.

### A1. Реализованный бизнес-функционал (source observed)
JWT resolution, verified email, first tenant/select, admin provision, own access, invite/accept/list, grant/assign/revoke/unassign, member/workspace lifecycle, account suspend/restore/delete, warehouse scope, transfer/recovery, global profile. Это наличие source route, не полное доказательство всех вариантов.

### A2. Недостающие операции
Новая обязательная бизнес-операция пока не доказана отсутствующей. Требуются точные контракты приглашение × first tenant (учёт INVITED membership), read-vs-revoke и recovery; не создавать дублирующих сервисов.

### A3. Обнаруженные технические дефекты
IAM-LOCK-01: прежняя локальная инверсия invite × accept — исправлена на source level; observed PG deadlock не заявлялся. Diagnostic selector R4-W0.1 отсутствовал в PG case — исправлен. Другие риски ниже не объявлены дефектом до проверки.

### A4. Выполненные исправления
e587373e production invite account order; 3821597b diagnostic selector; 91875ccd, 7521aaf8, 4c9ec98e, 520f26a9 — семь test methods. В данном инкременте только документация.

### A5. Фактические результаты тестирования
GitHub push run [46152516166](https://github.com/alimbetov/RM/actions/runs/46152516166) на reviewed SHA найден через Actions API, PostgreSQL job [141002001985](https://github.com/alimbetov/RM/actions/runs/46152516166/job/141002001985) QUEUED при проверке; H2 и populated PII также queued. Exact-SHA [46152516186](https://github.com/alimbetov/RM/actions/runs/46152516186) queued. Нет завершённого PASS/FAIL или JUnit XML этих запусков. Не переносить evidence на новый SHA.

### A6. Оставшиеся задачи
Получить actual PG results, исправить наблюдаемые failures; проверить invitation × first tenant/suspend/delete и reverse commit, signed A/B/AB, full independent rollback/restart, account deletion/read and warehouse scope; finish M1/M2/M3/M4 по конкретным methods; M8 HOLD.

### M0. Baseline / scope
CORE-IAM-01..06 (см. таблицу выше), global human user, owner, employee, buyer, PLATFORM_ADMIN; workload separate. Tenant selected only if active membership; first tenant and global account operations are global scope. IN: OIDC, email proof, organization/workspace, KMS/PII. OUT: CRM buyer link, SALES confirm/checkout, PICK/HANDOVER scope. No new controller, actual external IdP rollout or post-MVP functions.

### M1. Service contract inventory (bounded; method-by-method qualification NOT PROVEN)
FQCN prefix kz.rm.iam. Methods and selected contract observations at reviewed SHA; full per-method input/output/error/validation/caller inventory still open. Existing traceability/matrix and prior audit sections remain evidence anchors.

| Class | Actual entrypoints (selected verified source) | Tx / scope / key effect |
|---|---|---|
| OidcActorResolver | resolve | decoder, ACTIVE HUMAN subject, expiry; SecurityException, no business writes |
| OidcServiceActorResolver | resolve | workload separate audience/client/subject; not human |
| SelfServiceTenantOnboardingService | createFirstTenant, selectTenant | tx / readOnly; global actor lock and email proof, 6 PG effects, exact replay; select membership |
| EmailIdentityService | requestInitialVerification, myVerificationStatus, requestEmailChange, cancelEmailChange, confirmEmailChange, findOrProvision, queueVerification, verifyEmail, normalize | global identity; proof, crypto, email lifecycle; 10 tx annotations, individual writer/caller review open |
| MyAccessService | myTenants, myGlobalRoles, myFunctionalRoles | readOnly; fresh active account; membership/tenant predicates; separate statements read race open |
| TenantMemberEnrollmentService | invite, accept, list | tx; owner/account/tenant locks; invite/accept idempotent states and audit |
| VerifiedTenantRoleCommands / TenantRoleService | createRole, grant, revoke, assign, unassign, activateRole (facade) / setRoleActive, listRoles, listGrants, listAssignments, enable | facade VerifiedActor; transactional writer and tenant owner fence; explicit grants; audit |
| TenantAuthorization | require, requireForCommand, requireTaskRead, requireIntradayRead, requireOrganizationWriter | MANDATORY for command/task/intraday; actor/tenant/permission/owner, fresh DB and transactional Decision; no generic workload |
| TenantAccessStatusService | suspendMember, restoreMember, suspendTenant, restoreTenant | tx, owner-only, status CAS, last-owner protection, events |
| GlobalAccountStatusService / GlobalAccountDeletionService | suspendAccount, restoreAccount, deleteAccount | tx global admin + target; status, retention and revocation outbox; actual ACK separate |
| PlatformTenantBootstrapService / PlatformTenantRecoveryService | provision, recoverOwner | tx, global admin + target tenant contract, audit |
| TenantOwnershipTransferService | requestTransfer, acceptTransfer, cancelTransfer | tx, tenant ownership lifecycle; all writers lock graph pending |
| PlatformAdminGovernanceService | bootstrapFirstAdmin, grantAdmin, revokeAdmin | tx global admin guard; no tenant business access |
| WarehouseStaffScopeService | assign, revoke, requireAssigned | tx / MANDATORY; TENANT_RBAC_MANAGE + tenant/warehouse/staff, location/scope locks, audit; additional gate only |
| GlobalUserProfileService | myProfile, saveOwnProfile | global verified profile; crypto; detailed PII body review open |
| LegacyIamPiiMigrationService / IamPiiMigrationQualificationService | migrateBatch, migrateUser / inventory, assertBackfillAdmissible, assertReadyForPlaintextSeal | internal migration/qualification, not user operation; no production cutover claim |
| OidcRevocationOutboxWorker / OidcRevocationOutboxScheduler | processOne, dispatch | internal worker/scheduler; full tx/fencing/provider ACK review open |

### M2. BSR → method and test coverage
H/E/R/C/V/Rec = happy/error/retry/concurrent/revoke/recovery. NOT PROVEN for all six axes where actual run and all variants missing; source candidates are not PASS. Test classes and actual method names (full paths in prior history and traceability).

| BSR | Methods | Test anchors | Remaining / verdict |
|---|---|---|---|
| 01 | createFirstTenant/selectTenant; resolve; email proof | R4FirstTenantOnboardingQualificationTest.verifiedEmailFirstTenantIsAtomicAndExactRetryIsIdempotent; ambientTransactionRollbackRemovesAllProvisioningRowsAndAllowsExactRetry; twoVerifiedPrincipalsCompetingForSameTenantKeyLeaveOnlyOneOrganization; postgresProvisioningConstraintsAndCaptureTriggerAreInstalledAndValidated | signed/restart, physical catalog, mid-command injection, invite race; NOT PROVEN |
| 02 | resolve; createFirstTenant; myTenants | R4FirstTenantOnboardingQualificationTest.signedOnboardingDenialsAndReplayPreserveIndependentFootprint; independentFootprintRejectsForeignAndUnverifiedRequestsAndPreservesReplay | no side effects and read/revoke parity; NOT PROVEN |
| 03 | invite/accept; role commands; requireForCommand | IamUserOnboardingProcessQualificationTest.completePlatformAdminToOwnerToEmployeeRoleAndReadmission; oneLoginListsOnlyOwnTenantsAndDifferentFunctionalRoles; postgresInviteWaitsForEmployeeBeforeWorkspaceAndAcceptCanProceed; BusMvpServiceJourneyQualificationTest.busMvpJ1OrganizationEmployeeCustomerTaskSkuOrderStockHistoryPg | signed A/B/AB and all competing writers; NOT PROVEN |
| 04 | revoke/unassign; suspendMember; requireForCommand | SalesInventoryRbacQualificationTest.postgresSalesConfirmationFencesConcurrentPermissionRevocation; postgresSalesConfirmationFencesActualMembershipSuspension | both commit orders actual execution; NOT PROVEN |
| 05 | suspendAccount/deleteAccount; resolve; CRM/checkout dependency | PublishedQrCheckoutQualificationTest.qrMvpSuspendOrDeleteVersusCheckoutBothCommitOrders; CrmBuyerLinkQualificationTest.postgresBothCommitOrdersForDeleteVersusConfirm | link read, retention, full writer/ACK; NOT PROVEN |
| 06 | assign/revoke/requireAssigned; pick/handover dependency | QrWarehouseHandoverQualificationTest.qr06bPgHandoverCommitPrecedesConcurrentScopeRevocation; qr06bPgScopeRevocationCommitPrecedesHandoverAdmission (includes pick helper) | exact scope A/B, both orders and replay; NOT PROVEN |

### M3. Role × Operation (bounded)
| Operation | Admission | Allow / deny evidence source |
|---|---|---|
| First tenant | verified linked ACTIVE human + CURRENT verified email, no previous membership except exact replay | R4FirstTenantOnboardingQualificationTest positive/negative/replay |
| List/select own tenant | verified active account + active membership/workspace | R4FirstTenantOnboardingQualificationTest, IamUserOnboardingProcessQualificationTest |
| Invite/list/manage roles | active OWNER, enforced RBAC for enrollment, nondelegable TENANT_RBAC_MANAGE, same tenant object | IamUserOnboardingProcessQualificationTest.completePlatformAdminToOwnerToEmployeeRoleAndReadmission |
| Accept | invitee own identity, ACTIVE, matching INVITED MEMBER | same test + concurrentInvitationAcceptanceCreatesOneJoinEvent |
| Functional command | explicit tenant grant when enforced; owner status alone not business permission | UserRoleMatrixR31QualificationTest.urR31DualTenantMemberHasDifferentPermissionsAndRevocationIsLocal |
| Suspend/delete global | global administrator policy, not tenant OWNER | PublishedQrCheckoutQualificationTest.qrMvpSuspendOrDeleteVersusCheckoutBothCommitOrders |
| Warehouse grant | TENANT_RBAC_MANAGE and active member/location | QrWarehouseHandoverQualificationTest scope anchors; full allow/deny map open |
| Warehouse operation | domain grants + tenant/warehouse/staff scope | same scope tests; no implicit grant |
All rows NOT PROVEN at SHA; complete permission-by-operation map and allow/deny of each actual method remain open.

### M4. Tenant isolation
VerifiedActor is global identity, tenantId explicit and verified via workspace/membership; grants join tenant_id, warehouse uses tenant+warehouse+actor. First-tenant/Global IAM intentionally not tenant-scoped; no trust of raw actorId externally. MyAccessService reads separated statements and does not predicate org.status in myTenants: reconcile authority and concurrent read contract, not confirmed leak. Legacy unenforced permission fallback requires admission review; no removal without policy. Async revocation and workload scope owner review open. A/B/AB and IDOR test sources exist; full source inventory and actual execution NOT PROVEN.

### M5. Local gap register
| ID | Classification / BSR | Priority / action |
|---|---|---|
| IAM-G01 | Evidence: actual PG and exact-SHA, all 6 | Critical — obtain existing jobs/results; fix observed failure |
| IAM-G02 | Concurrency/contract: invite × first tenant/suspend/delete, 01–03/05 | Critical — deterministic PG schedules, reconcile INVITED eligibility; minimal fixes only |
| IAM-G03 | Recovery: rollback inside command and restart/replay, 01/02 | High — independent six-effect oracle |
| IAM-G04 | Permission/isolation variant: signed combined AB, read revoke, warehouse, 03–06 | Critical — reuse existing tests and add only missing variants |
| IAM-G05 | COMMON transport error mapping / legacy enforcement / PII external ACK | High — verify contract and applicable stage, RFC only if required |
These are open qualification/contract gaps, not five demonstrated production defects. No new service yet warranted.

### M6. Missing service contracts
No confirmed absent mandatory service operation. Do not create new service. If M5 finds missing behavior, specify existing owner, signature, error, transaction, RBAC/tenant, event/receipt, tests before coding.

### M7. COMMON
Reuse VerifiedActor, OidcActorResolver, DomainPermission, TenantAuthorization, VerifiedTenantRoleCommands/TenantRoleService; see COMMON C1–C9. Error mapping RFC deferred to verified transport need; no new TenantContext/RoleAssignmentService. No proven local duplicate in bounded source review; repo-wide scan NOT PROVEN.

### M8. DoR
All CORE-IAM-01..06 NOT PROVEN, module HOLD. Actual PG plus no unexpected skips, all applicable variants, independent oracles, tenant/permission checks, stable error contract and existing Exact-SHA. No controller, no ORG admission. No percent.

### M9. Dependencies
IN: KMS/email crypto, real OIDC external at applicable G2, organization/workspace and warehouse IDs. OUT: CRM link + PII, SALES/INV dual permissions, QR buyer status, PICK/HANDOVER warehouse scope, Intelligence native capture trigger; audit and outbox. Owner preserves evidence and domain effects; only review seam, not other modules' full bodies.

### M10. MVP contribution
Identity, first workspace, tenant membership, scoped grants, account/revocation and warehouse gates for BUS-MVP-J1/QR-MVP-J1. Final MVP spec to assemble after module and cross-domain reviews; no premature freeze claim.


## IAM-G01–G05 — increment: account FK writers and actual evidence (2026-11-28)
Reviewed SHA `00a5f0e0a2cf16368e7891b340e6c8fc0cd81ea2`. **NOT PROVEN / IAM HOLD.** Real Actions API found historical strict PG job [140999663978](https://github.com/alimbetov/RM/actions/runs/46151745105/job/140999663978) at `5d224cb98d397335bf97fcece1e2bf9a1947d3ec`: log reports 27 run, 0 failures/errors/skips, including 9 BusMvpServiceJourneyQualificationTest; compile/test success at that SHA, not full IAM or current exact SHA. Domain Security runs 46151745031, 46152010938, 46152516166 CANCELLED; current run [46153158704](https://github.com/alimbetov/RM/actions/runs/46153158704) pending and Exact-SHA 46153158764 pending at inspection. No final evidence. Avoid repeated doc-only pushes while qualifying candidate.
- **A3/A4 / M5 IAM-G02/G04:** source-confirmed additional lock-order inversions: TenantRoleService.assign INSERT FK `fk_user_role_account`; TenantOwnershipTransferService.requestTransfer INSERT/changed target FK `fk_owner_transfer_to`; WarehouseStaffScopeService.assign INSERT FK `fk_warehouse_scope_actor`. These previously acquired workspace before target FK; employee accept/other account-first writer can wait for workspace while holding target UPDATE. Local source correction uses existing TenantAuthorization.lockAccountsForWrite (package-private MANDATORY) with ordered account UPDATE, then existing authorization, and no permission or schema change; invite reuses it via role service. Transfer rechecks actor expiry. Scope grant keeps existing owner/warehouse/member checks. No claim of observed deadlock or global graph closure; assess added account contention. 
- **A5 / M2:** existing IamUserOnboardingProcessQualificationTest.postgresRoleTransferAndWarehouseGrantWaitBeforeWorkspace verifies signed owner/staff, actual pg_blocking_pids and independent workspace NOWAIT, replay accept, exact role assignment/request/scope/audit counts. NOT RUN. 
- **A6:** finish invite × first tenant/suspend/delete and reverse order; mid-command failure/restart, signed combined AB, read-vs-revocation, legacy admission and external provider ACK. Global admin guard and other account FK writers need review; no claim that every writer is now ordered. IAM-G01 remains Critical NOT PROVEN, IAM-G02/G04 partly remediated, G03/G05 open. ORG/controller HOLD.

## IAM-G02/G03 — first tenant replay and invitation/lifecycle schedules (2026-11-28)
Reviewed SHA `8546ab6bd60cb513845419c77f541868e8d61c80`. Parallel ORG documentation/test commit already present; no ORG work or admission in this increment. Previous PG job 141005065863 CANCELLED; current Domain Security run 46153632075 pending at review, manual module 46153632105 PG skipped. No actual new PASS. 
- **A3/A4:** SelfServiceTenantOnboardingService.createFirstTenant rejected matching replay once owner acquired any later membership, contrary to R4-W0.1 exact replay. Matching active owner/payload guard stays unchanged; multi-membership replay additionally requires existing self-provisioning event (actor=target=owner). New tenant still requires zero memberships, including INVITED/inactive; whether unsolicited invitations should affect first-tenant eligibility is a policy question, not silently changed. No additional grants/writes. Recheck actor expiry after account lock.
- **A5:** R4FirstTenantOnboardingQualificationTest adds exactFirstTenantReplaySurvivesLaterInvitationAndAcceptedMembership, postgresInvitationVersusFirstTenantBothCommitOrders, postgresInvitationVersusGlobalSuspendAndDeleteBothCommitOrders, postgresWorkspaceKeyCollisionRollsBackOrganizationInsertAndAllowsRetry. Last test uses real competing workspace PK, actual PG blocking edge, rollback of earlier org INSERT and successful retry with different key. All new tests NOT RUN. Existing test suite reused, no new files/migrations/gates.
- **A6/M8:** actual PG execution and current Exact-SHA, read fencing, global admin graph, crash/restart, signed AB business variants and G05 remain open. IAM HOLD; no new domain admission.

## IAM-G04/G05 — IAM read fencing and compatibility boundary (2026-11-28)
Reviewed SHA `6213cc270aaa7f0244f2c8b4156a029b8c3e50de`. Prior PostgreSQL run 46153753571 cancelled (all 3 jobs); current 46153812618 pending, Exact-SHA 46153812622 queued. No new executed PASS.
- **G04 source fix:** MyAccessService.myTenants/myGlobalRoles now use one statement snapshot (active HUMAN account + data; empty valid results distinct from inactive denial); these global metadata lists linearize at statement snapshot, not multi-workspace lock or authorization permit. myFunctionalRoles uses existing account/workspace fence in writable transaction, fresh membership then tenant role projection. TenantRoleService.listRoles/listGrants/listAssignments now use requireForCommand within writable tx instead of unfenced require. No schema or permission change. Main CRM/SALES/INV/Catalog/ORG/Files query owners already use command fence; no rewrite. Not exhaustive whole-repo read audit.
- **G04 evidence:** existing IamUserOnboardingProcessQualificationTest adds signedDualTenantEmployeeHasIndependentGrantsAndReadmission (actual invite/accept, A/B different roles, cross-role denial, storefront and audit SQL oracle, local membership suspension) and postgresFunctionalRoleReadAndMembershipRevocationFenceBothCommitOrders (actual pg_blocking_pids, read first and revoke first). NOT RUN.
- **G05 policy:** SEC-R1.1 explicitly permits bounded legacy reads and OWNER/ADMIN/MANAGER legacy operations until enforcement; new tenants enforced from provisioning. Existing UserRoleMatrixR31QualificationTest legacy test extended to exhaustive MEMBER enum allowlist and final-grant revocation (enforced stays true, all member permissions denied). No policy removal, no new permissions. NOT RUN. Existing legacy higher-role allowances remain governed by SEC-R1.1, populated legacy migration/admission evidence and external provider ACK not closed.
- **Remaining:** G01 actual exact SHA PG; G02 global writer graph and all prepared tests; G03 real restart; G04/G05 actual execution, other read routes and transport/provider obligations. IAM remains HOLD, no ORG admission. No new files, migrations, controllers or gates.


## IAM qualification CI recovery (2026-11-28)
Actual historical failure: [Impact Shadow 46152516022/job 141001997321](https://github.com/alimbetov/RM/actions/runs/46152516022/job/141001997321), `INVENTORY_INVALID` from verify_rm_development_admission.load_contract. Reproduced the workflow-blob mismatch against the current Git tree at `7b889eb663319dd131c38b6d97ced4f7027d31f3`: 42 declared / 42 present, exactly one drift. The earlier R4-W0.1 PG selector correction (3821597b) changed rm-manual-module-tests.yml without updating its advisory inventory row. Reviewed old/current workflow contents: only the additional PG selector line differs. Corrected only its reviewedBlob, f60731bb103198124c55c2aee67ab0f824c70b7c → 421f366473e52f2c6e710a60e1b164f130841a30; historical registry baseline, all 12 mandatory gates, EXECUTE_REQUIRED, UNQUALIFIED and evidence reuse FORBIDDEN unchanged. No Java/test/workflow changes. Actual CI rerun remains required.
Previous IAM candidate 40621bb1 Domain Security 46153967463, Development Admission 46153967572 and Exact-SHA 46153967617 cancelled; branch advanced by parallel CRM test/doc commit. Historical TASK R3.2A 46151966934 Maven dependency resolution HTTP 429 (not an IAM failure). Current candidate PG/Exact-SHA must complete before IAM Service Freeze. Do not enter ORG in this workstream.

## RM-XD-R1.0D.2 — Ownership transaction and concurrency evidence candidate

Reviewed baseline ef70caf9031ccd21a1854969c04187c9d09b1923: 40/40 registered checks successful, QA-01B PASS, Development Admission PASS, 14/14 IAM governance and 123/123 QR warehouse PostgreSQL cases. Business Qualification HOLD (56 semantic gaps); separate QR-06B populated no-show upgrade did not run on that baseline. Do not inherit prior SHA evidence.

Existing IamAdminOwnerGovernanceQualificationTest adds five named cases: accept/cancel and accept/suspend (both actual PG lock orders), ambient rollback of complete acceptance and exact retry, scoped PG failure on former-owner demotion after observing successor promotion, and normal transfer vs recovery (normal acceptance first with active owner, recovery first with exceptional zero-active-owner imported fixture). Each verifies independent SQL owner/request/event state; rollback compares all tenant membership roles/status/versions, request timestamps/versions and audit identities. Recovery may not give administrator tenant RBAC. Four new PG-only methods, one portable. No production service, role policy, DDL, controllers or business scope change. The five methods become mandatory in QA-01B PostgreSQL artifact. The existing QR-06B workflow also triggers on governance suite changes, so the current candidate can run the remaining prior no-show migration check. Workflow inventory reconciled only for that path filter; no weakening of existing gates.

Runtime compilation/tests NOT_RUN until CI. D.3 role/warehouse and multi-tenant policy verification, D.4 hard process crash and durable replay across subsequent request generations, read/history obligations and remaining global writer graph are open. No service freeze or production admission.

## RM-CI — populated PII Maven Central recovery

Candidate 30d454104f13e01e35f64819b5c5799a34a2531f, [postgres-pii-populated job 141241368435](https://github.com/alimbetov/RM/actions/runs/46229320588/job/141241368435): Maven Central HTTP 429 while resolving maven-clean-plugin:3.5.0 POM, before test execution. Added a separate clean test-compile dependency/compilation preflight with at most three attempts, -U and 30/60-second backoff only for a Central artifact-transfer HTTP 429. Other errors and exhausted retries exit nonzero. The original clean verify, populated fixture, dump/restore oracle, artifacts, mandatory workflow identity and exact-SHA admission policy are unchanged; no retry of database tests. A new push is necessary because partial reruns are not admitted. The change mitigates the observed pre-test rate limit, does not guarantee Maven availability during subsequent verify. Runtime qualification pending; production HOLD.

## RM-CI — shared pre-test dependency protection (H2 / PostgreSQL / PII)

Candidate 60ffff330193eee2a8d1cf8ecee2b21067eecd1f: [PII populated job](https://github.com/alimbetov/RM/actions/runs/46230310850/job/141244483221) PASS, 10 tests with zero failures/errors/skips and dump/restore PASS; [H2 job](https://github.com/alimbetov/RM/actions/runs/46230310850/job/141244483451) failed before tests with the same Maven Central maven-clean-plugin:3.5.0 HTTP 429. Extracted the existing preflight into .github/scripts/rm-maven-preflight.sh and invoke it in all three jobs of the mandatory Domain Security workflow. Locally checked Bash syntax and six isolated fake-Maven cases: immediate success; 429/429/success; exhaustion; compilation failure; unrelated 429; 429 then compilation failure. All six passed, including exact exit status, attempt count and 30/60-second backoff. Actual Maven/PG/H2 qualification remains pending. The existing PG classpath step, clean verify invocations, PII restore oracle, artifact names and release gates are unchanged. No business or migration edits; no retry of qualification tests; persistent rate limiting or a later plugin download can still fail the workflow. No production admission.

## IAM lifecycle modernization — additional enterprise and post-login access candidate

Baseline 5bb51c2a33ac973e62cbdad2e37efec887e01f08: Domain PostgreSQL and Exact-SHA/Development PASS; Radar performance remains independently RED. Added explicit createAdditionalTenant for active HUMAN OIDC-linked email-verified users with an existing active organization membership, using the existing transactional provisioning footprint and replay guards; createFirstTenant retains the existing membership exclusion. Additional replay requires matching active ownership/payload and original TENANT_PROVISIONED actor evidence. Commercial quotas/entitlements are not implemented by this service. MyAccessService exposes only self pending invitations and tenant-level effective permissions (active role union or existing legacy policy, nondelegable OWNER management, no worker-only permission); snapshot is not a command permit, and warehouse/object/state gates still apply. Human enrollment rejects service identities and checks token expiry after locks. Four additional integration tests cover eligibility/replay/rollback, independent memberships, pending invitation isolation and role union/revoke/deactivation/suspension. Existing tests retained. No controller, migration, external IdP setup, CI policy or production admission change. First OIDC account provisioning remains open: automatic unknown-subject admission would conflict with deletion clearing external_subject; require a trusted registration lifecycle, provider-side identity proof and approved anti-resurrection policy. No account created by login. Invitation decline/revoke/expiry and offboarding/rejoin require separate durable lifecycle contracts. Candidate exact-SHA runtime pending.

## RM-IAM-R3.1A — explicit OIDC registration approval candidate

Baseline ba105dea7330e9660aee022f6db8db561e7d9d26: 23/23 workflows GREEN. Additive changesets 0261–0262 introduce a pseudonymous append-only registration receipt (HMAC-SHA256 over issuer and subject, separate 32-byte key; no JWT or email in receipt). New conditional application service requires existing verified platform administrator, dedicated human registration client, verified issuer/signature/single audience/access-token purpose and bounded freshness, with existing global administration guard and service-owned READ COMMITTED transaction. No automatic linking by email, no roles/memberships, no JIT login, no controllers. Login continues to deny unknown or inactive subjects. Exact same approver and active identity replay returns same receipt. Deleted new account cannot be re-created from same fingerprint; retained legacy encrypted revocation history is checked irrespective of ACK state. Limit 10,000 history rows, unreadable history fails closed. This bounded operator-only transitional check is NOT scalable public registration. Default disabled: before enabling, provider human-client admission, independently verified historical deletion completeness (including pre-outbox deletion), issuer immutability, dedicated fingerprint key lifecycle/rotation, retention/privacy approval and external rate limits must be resolved; history-reconciled config is an operator assertion, not proof. No external Keycloak or email delivery claim. New five tests exercise signed first registration to login/email/tenant/role, invalid proofs/non-admin/legacy link denial, suspend/delete replay, legacy history ACK and concurrent exact replay. SQL and Java qualification pending. Production HOLD. Next R3.1B: indexed historical backfill, provider-issued purpose-bound registration admission and deletion/registration commit-order proof; R3.2 external registration/login/session and email transport.

## RM-IAM-R3.1B.1 — indexed retirement history, operator-only candidate

R3.1A d25633d1d3be9a416735aa2fe7e2401ac09494c9 exact SHA: 36/36 workflows success, 1323 PG tests, 25 skipped, 5/5 registration tests passed. Additive 0263–0264 preserve per-deletion HMAC retirement evidence, pin issuer/key, guard outbox identity, prevent unindexed/unfinished outbox removal and immutable index mutation on PostgreSQL. Bounded 1..500 backfill, service-owned transaction and existing global admin guard; new registrations fail closed while any retained outbox row is unindexed. Matching identity lookup uses index, no historical decryption in approval. Existing active receipt replay is unchanged after key initialization. New deletions are reconciled by subsequent batches; completeness anti-join still scans retained outbox in worst case; no public/self-service throughput claim. No automatic purge job; deletion authorization/retention rules remain separate. Missing history before migration, deployment key lifecycle, provider-issued registration proof, old writer rollout and legal retention approval remain HOLD. H2 only smoke, PG trigger proof mandatory. Added two tests (batch/resume/purge denial; PG immutable index/outbox guards). Existing tests retain checks and prepare index using real backfill. No controllers or Login changes. Next R3.1B.2: concurrent deletion/index qualification, transactional retirement write path and purpose-bound provider registration proof; independent external IdP qualification before self-service.

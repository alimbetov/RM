# RM-SFC — навигация и общие правила модульной квалификации

**Ветка:** base_dev. **Дата:** 2026-11-28. Исходный монолитный RM-SFC-R1.md заменён модульными ТЗ; [полный исходник на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Общие правила остаются едиными, рабочие записи ведутся только в соответствующем модуле. Этот индекс не является новым release gate или самостоятельным доменным ТЗ.

## Карта модулей

**Phase 0 / Shared Kernel:** [RM-SFC-COMMON-R1.md](RM-SFC-COMMON-R1.md). 25 доменных/функциональных ТЗ + 1 COMMON вне 59 BSR.

| Модуль | Базовые обязательные BSR | ТЗ |
|---|---:|---|
| IAM — идентификация и управление доступом | 6 | [RM-SFC-IAM-R1.md](RM-SFC-IAM-R1.md) |
| Organization — организации и локации | 2 | [RM-SFC-ORG-R1.md](RM-SFC-ORG-R1.md) |
| CRM — клиенты, контакты и взаимодействия | 6 | [RM-SFC-CRM-R1.md](RM-SFC-CRM-R1.md) |
| Catalog — номенклатура и цены | 3 | [RM-SFC-CATALOG-R1.md](RM-SFC-CATALOG-R1.md) |
| Storefront — витрина и предложения | 3 | [RM-SFC-STOREFRONT-R1.md](RM-SFC-STOREFRONT-R1.md) |
| Sales — заказы | 10 | [RM-SFC-SALES-R1.md](RM-SFC-SALES-R1.md) |
| Inventory — складской учёт | 2 | [RM-SFC-INVENTORY-R1.md](RM-SFC-INVENTORY-R1.md) |
| QR Commerce — QR-покупка и переговоры | 7 | [RM-SFC-QR-R1.md](RM-SFC-QR-R1.md) |
| Picking / Handover — комплектация и выдача | 5 | [RM-SFC-PICKING-R1.md](RM-SFC-PICKING-R1.md) |
| Returns — возвраты | 5 | [RM-SFC-RETURNS-R1.md](RM-SFC-RETURNS-R1.md) |
| Tasks — задачи | 2 | [RM-SFC-TASKS-R1.md](RM-SFC-TASKS-R1.md) |
| Files — файлы и медиа | 1 | [RM-SFC-FILES-R1.md](RM-SFC-FILES-R1.md) |
| FX — валютная политика и Smart FX Shield | 1 | [RM-SFC-FX-R1.md](RM-SFC-FX-R1.md) |
| Finance — финансовые инварианты | 1 | [RM-SFC-FINANCE-R1.md](RM-SFC-FINANCE-R1.md) |
| Cross-domain — междоменные сценарии | 5 | [RM-SFC-CROSS-DOMAIN-R1.md](RM-SFC-CROSS-DOMAIN-R1.md) |
| KMS — криптография и ключи | — | [RM-SFC-KMS-R1.md](RM-SFC-KMS-R1.md) |
| GEO — территориальные справочники | — | [RM-SFC-GEO-R1.md](RM-SFC-GEO-R1.md) |
| Audit — аудит и retention | — | [RM-SFC-AUDIT-R1.md](RM-SFC-AUDIT-R1.md) |
| Intelligence — аналитическое ядро | — | [RM-SFC-INTELLIGENCE-R1.md](RM-SFC-INTELLIGENCE-R1.md) |
| Scheduler — вычислительный контур | — | [RM-SFC-SCHEDULER-R1.md](RM-SFC-SCHEDULER-R1.md) |
| Radar — контроль сроков | — | [RM-SFC-RADAR-R1.md](RM-SFC-RADAR-R1.md) |
| Reporting — отчётность | — | [RM-SFC-REPORTING-R1.md](RM-SFC-REPORTING-R1.md) |
| EVT — Event Builder (first-class business automation) | — | [RM-SFC-EVT-R1.md](RM-SFC-EVT-R1.md) |
| **Всего базовых BSR** | **59** | 15 групп, остальные модули вне данного знаменателя |

**Текущий приоритет:** [IAM](RM-SFC-IAM-R1.md) — завершить фактическую PostgreSQL-квалификацию и исправить подтверждённые дефекты. [Organization](RM-SFC-ORG-R1.md) после IAM closure. [Reporting](RM-SFC-REPORTING-R1.md) сохраняет независимый P4.1A.5-Q → P4.2 после GREEN. 6 частично проверенных / 53 ожидают аудита / 0 новых полностью квалифицированных. Это прогресс аудита, не процент реализованного функционала.

Исторический знаменатель 59/64, две BUS-TASK addendum variants, 383 master records, 75 R3 и все existing registries сохранены без изменения scope/evidence. Глобальная семантика NOT_MEASURED и Production HOLD. Дополнительные модули не увеличивают базовые 59 и не разрешают post-MVP работу.

### Активный scope — CR-MVP-FINANCE-FOCUS-01 (2026-12-09)

Marketing и Subscription исключены из активной карты; [Marketing (архив)](RM-SFC-MARKETING-R1.md), [Subscription (архив)](RM-SFC-SUBSCRIPTION-R1.md) остаются историей решений. Активный R3 product view после уточнения R1: 64 требования / 13 доменов, исторический baseline 75/16 сохранён для CI. 59 обязательных BSR не сокращаются. Finance: [только обзор существующих данных](RM-FINANCE-MVP-FOCUS-R1.md); FIN-01..04 и SAL-07 PARKED, никаких новых финансовых сервисов; Tasks — закрытие текущих API и BSR. Production HOLD.

## Общий стандарт (перенос из исходного ТЗ)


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

## SFC-R1.0B.1 — fixed-SHA inventory and initial semantic reconciliation
Snapshot 0cae504294a810363dd8396bd164d314b8c51c77: 298 tracked Markdown/JSON documents under docs/, 12 selected contract reviews, 286 pending semantic review. [Document inventory](RM-SFC-DOCUMENT-INVENTORY-v1.json) binds each path to blob SHA; [normative conflict register](RM-SFC-NORMATIVE-CONFLICT-REGISTER-v1.json) records six findings. The old 118-document queue is a historical subset; 383 scenario records are not a unique requirements denominator. No claim of exhaustive semantic extraction. Preserve P4.1A.5-Q → P4.2 after actual GREEN; Radar F2H deferred until measured need and explicit CR; no runtime/CI changes. Next: SFC-R1.0B.2 section-level requirement extraction, aliases and scope crosswalk, prioritizing P4 without delaying it.

## SFC-R1.0B.2A — initial requirements extraction and scope crosswalk
[Requirements crosswalk](RM-SFC-REQUIREMENTS-CROSSWALK-v1.json) on 1eb27b97cbdd00ccfe5751ea48b9bba3b996bfa5 extracts 35 grouped requirements from selected normative sections, preserves all 383 source scenario records, proposes related links for 76 records; 307 unmapped. No alias equivalence or unique requirement denominator claimed. Scope classifications apply to extracted groups only, not entire related scenarios. Reporting P4.1A.5-Q → P4.2 after GREEN; reporting CR trace remains open, no new scope. F2H deferred. Next B.2B: section-level extraction across remaining documents and semantic alias/variant adjudication; no gate change.

## SFC-R1.0B.2B.1 — source obligations, semantic identity and P4 section extraction
[Atomic requirements register](RM-SFC-ATOMIC-REQUIREMENTS-v1.json), reviewed a464b0694dd471345f873b0cfcb9a31a238b3833: 85 obligation records (56 CORE/TASK source scenarios and 29 selected MIC/Radar/Reporting section obligations), 36 explicit same-source identity matches, 112 B5 source variants with expected behavior and missing evidence preserved. No cross-family equivalence or new unique denominator. Mandatory variant and method qualification remain OPEN. Reporting P4.1A.5-Q → P4.2 after GREEN; F2H deferred. Next: CRM/R3/DUAL/BSR overlay semantic extraction and variant adjudication. No runtime, migration, CI or admission change.

## SFC-R1.0B.2B.5 — consolidated canonical index and remaining domains
[Canonical index](RM-SFC-CANONICAL-INDEX-v1.json) preserves 383 master IDs, all 75 R3 requirements, 373 IDs linked to prior registers/R3 and 10 remaining source reviews without claimed equivalence, 24 selected remaining-domain obligations and five findings. Source snapshot 3de88d8bd6eb5dbf97b7e225ae72c9a58725da51 has 307 Markdown/JSON documents including parallel Reporting FC. No unique atomic denominator or complete section-level semantic coverage. I18N count corrected; legacy RustFS runbook scope clarified. Full R1.1 admission HOLD until B.2B.5-Q closes section/variant/scope gaps. Reporting P4.1A.5-Q -> P4.2 after GREEN independent; Radar F2H deferred. No runtime, migrations or CI changes.

## SFC-R1.0B.2B.5-Q — structural closure and bounded method-review baseline
Reviewed 88caefe1a72013801b4c6984d7b0a6dc84d61c2e. Existing [canonical index](RM-SFC-CANONICAL-INDEX-v1.json) updated in place. All 383 keys, 437 source selectors across seven sources, 36 explicit source-identity aliases and 797 prior registry links validated; 16 related/source-declared links added for the remaining ten IDs (no inferred equivalence). Base BSR source denominator 59 REQUIRED_FOR_MVP / 64 total (2 regression, 3 historical POST_MVP); preserve two BUS-TASK addendum variants. 308-doc tree snapshot, three changed blobs and one added registry relative to the prior snapshot; path coverage not section coverage. Full semantic and unique atomic denominator NOT_MEASURED; global SFC-R1.1 admission HOLD. The 59 explicit BSR cases are ready for bounded method review without claiming global closure. Reconcile outstanding sections and scope/variant decisions in existing index, not new layers. Reporting C02/C06 OPEN; P4.1A.5-Q -> P4.2 after actual GREEN independent. Radar F2H deferred, FX_AUTO/external sends/P6 not activated. No runtime, migration, CI or release-policy changes.

## Правила миграции ссылок

В исторических JSON snapshots старый путь/хеш сохраняется как evidence на соответствующем SHA; для новых работ использовать таблицу модулей и `moduleNavigation` канонического индекса. Отдельная сверка всей документации остаётся открытой. Не переписывать историю, не переносить старые PASS на новый SHA.

## Модульный процесс R1.1A
COMMON C1–C9 → IAM → ORG → 12 остальных предметных модулей → Cross-domain → RM-SFC-MVP-R1.md (только при завершении сборки). В каждом ТЗ вести A1–A6 (функции, отсутствующие операции, дефекты, исправления, actual tests, остаток) и M0–M10 (baseline, contracts, BSR coverage, roles, tenant, gaps, missing contracts, COMMON, DoR, dependencies, MVP contribution). Не дублировать общий контракт. PASS/FAIL/NOT PROVEN/GAP; no progress percent. 59 — базовый BSR denominator, не полный expanded MVP: CR-MVP-INTELLIGENCE-EVT-01 и Radar R0.1 остаются в утверждённом scope, KMS/GEO/Audit — необходимые dependencies, Marketing/Subscription/ML и полный Finance — post-MVP. Reporting independent priority preserved. No new controllers before applicable G1/Global DoR; existing gates authoritative.

## RM-DOC-RESET-R1 — Documentation Reconciliation

Baseline `61431ae872cc6e3c4bb64a4738fad1bea18c7726`. **INVENTORY COMPLETE / SEMANTIC RECONCILIATION OPEN / DELETION HOLD.** Единый управляющий реестр — существующий [canonical index](RM-SFC-CANONICAL-INDEX-v1.json), секция `documentationReset` (целевая консолидация, не отмена действующих контрактов).

Зафиксированы 344 docs (path/blob/предварительная классификация), 321 production Java, 147 test Java, 102 Service-suffix классов, 25 модулей + COMMON и 109 кандидатных функциональных групп. Сохранены прежние 383 записи и 59 базовых BSR. Проверены выбранные CI-ссылки: 13 защищённых путей; полный consumer audit ещё не выполнен. Ноль документов разрешено к удалению. Действующие Freeze/CR, Platform Standard, domain DEC, evidence и CI gates не изменены. Следующий шаг: section-level semantic reconciliation и method/SQL mapping в этом же реестре, без новых ТЗ. Статусы реализации и квалификации не повышались.


## RM-BPC-R1 — Business Process Closure

На baseline `b0e697475ee2cd119b189e0176ca5d339943e676` в существующий canonical index добавлена секция `businessProcessClosure`: 25 пакетов (23 в очереди проверки действующего scope, 2 POST-MVP), 181 кандидатных процессных групп и точное взаимно однозначное распределение 59 обязательных BSR по 15 модулям. Процессные группы не являются новым знаменателем покрытия. Для каждого пакета сохраняются исходное ТЗ, ограничения scope, кандидаты сервисов/контроллеров/DTO, M0–M10 и существующие gates. Новая работа только после method-level gap review; отсутствие отдельного контроллера не считается дефектом для internal-only capability. No scope or admission change. Next: DTO/controller/validation/service sufficiency review in this same index.


## Owner decision 2026-12-03 — first-class Event Builder
EVT (BPC-23) is a first-class business automation module with independent RM-EVT-FINAL assessment, not a Reporting or Intelligence submodule. All 25 existing canonical modules plus COMMON remain in the closure inventory, including Finance, GEO, Audit, Cross-domain, Marketing and Subscription. Each receives a separate scope/contract/implementation/evidence/admission assessment; post-MVP entries remain visible without automatic implementation authority. Notification & Email Delivery is a separately assessed EVT capability shared through explicit owner ports, not a duplicate domain registry entry. Marketing owns campaigns, CRM owns contact/consent, IAM owns identity messages. Advertising, external email and broader automation are product roadmap targets, not authorization to send now. Existing EVT-01 in-app/mock scope, 59 base BSR, historical evidence and release gates unchanged. PERF expansion remains frozen.

## One RM — integrated closure direction
See [RM-BACKEND-CLOSURE-R1](RM-BACKEND-CLOSURE-R1.md) and [Cross-domain](RM-SFC-CROSS-DOMAIN-R1.md). Canonical index backendClosureNavigation.integrationPolicy maps all 25 existing modules plus separate EVT delivery capability and COMMON, preserving scope, 59 BSR, existing gates and historical evidence. Independent module review plus end-to-end owner/consumer reconciliation; no new runtime admission.

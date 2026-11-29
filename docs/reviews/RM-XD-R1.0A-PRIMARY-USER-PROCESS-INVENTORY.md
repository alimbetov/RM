# RM-XD-R1.0A — Primary User Process Inventory & Scenario Reconciliation

**Date:** 2026-11-29 · **Branch:** base_dev · **Reviewed SHA:** `b19f9ec12372fc2d763447d2e8829e6c5f817003`  
**Status:** STRUCTURED RECORD INVENTORY COMPLETE / CANDIDATE LINKING COMPLETE / SEMANTIC REVIEW PARTIAL / SERVICE & PG NOT_RUN / PRODUCTION HOLD.

## 1. Результат и границы

[Норматив XD-R1](../spec/RM-XD-R1-USER-PROCESS-FIRST-CROSS-DOMAIN-QUALIFICATION.md). [Производная карта](RM-XD-R1.0A-PROCESS-CROSSWALK-v1.json) содержит по одному ключу на каждую из 383 записей Master Registry (blob `cdbe409b6d7ae1a46d7133818461cefd07df7c26`), без копирования исходных titles/scope/status или изменения канонических IDs. Классификация по namespace, title/семействам и BSR overlays; для десяти BSR без title проверены historical openRequirement и ownerGroups. Проверены unique keys, ссылки alias candidates, отсутствие нераспределённых ключей, диапазон 30 UP. Это статическая семантическая классификация кандидатов, не проверка каждого варианта/метода/SQL. Никакого нового BSR denominator, PASS или автоматического merge aliases.

| Измерение | Результат |
|---|---:|
| Записи исходного master | 383 |
| Уникальные ключи с классификацией | 383 |
| Прямой primary UP или supporting UP | 379 |
| Сквозные control records (без отдельной UP-цели) | 4 |
| Unassigned records | 0 |
| Семейства UP рассмотрены | 30 |
| Alias-review groups (не удалять/не объединять) | 9 |
| Непроверенная целиком очередь нормативных документов из master | 118 |
| Новые квалифицированные варианты | 0 |

Классы: ANALYTICAL_VARIANT=99; SUPPORTING_CONTROL=31; USER_JOURNEY_OR_VARIANT=231; CROSS_CUTTING_CONTROL=4; CAPABILITY_GROUP=18. Primary — ровно одна основная группа; related — необязательные дополнительные связи. 383/383 — покрытие классификацией, не завершённость продукта и не функциональное покрытие. R3 INT — CRM Interaction, не Intelligence; B5 analytical variants — не отдельные пользовательские процессы. BSR-FIN-01 — no fake money, BSR-FIN-02 — исторически POST_MVP; старые BSR-INS overlays не определяют текущий scope INT. DUAL TASKS-LATER не отменяет актуальный TASKS basic. CORE-XD-03/04/05 и SHR-E2E-17 — cross-cutting, не искусственные user actions. Нормативные source variants, full semantic extraction, current scope, actual provider/consumer graph и tests ещё открыты.

## 2. Все пользовательские семейства

Primary / related — число ссылок именно в этой карте. Нулевой primary не означает отсутствие требований: отдельные Radar, EVT, Reporting, lifecycle specifications не исчерпываются Master Registry.

| UP | Цель | Primary / related | Что проверить в пользовательском маршруте | Результат / пробел |
|---|---|---:|---|---|
| UP-01 | Identity | 10 / 10 | Проверить подтверждение/смену email, восстановление доступа, пользовательский статус ошибки; внешний IdP/email отдельно. | Профиль и proof есть; external evidence не переносить из старых тестов. |
| UP-02 | Tenant onboarding | 17 / 7 | Проверить первый tenant, повтор ключа, selection и создание/изменение локации, конфликт архива склада. | Owner/tenant selection, ORG→Inventory запрет; exact service journey. |
| UP-03 | Staff enrollment | 11 / 6 | Приглашение существующего OIDC-пользователя есть; email/phone invite без аккаунта, revoke/decline/expiry, статус приглашения. | F01; сверить draft/approved contract, не активировать доставку. |
| UP-04 | Staff lifecycle | 1 / 11 | Карточка/поиск сотрудников, LEFT, offboarding, rehire, передача ответственности, изоляция B. | F02; suspend не равен увольнению, требуется решение о кадровых атрибутах. |
| UP-05 | Ownership/recovery | 1 / 0 | Owner transfer/recovery, suspend/restore, отказ при последнем owner; подтверждение и история. | Проверить active owner/governance, независимые тесты. |
| UP-06 | Customer | 28 / 42 | Customer/contact create→get/list→update→archive/restore, primary contact, PII. | Проверить CRM lifecycle, exact search and read-after-write. |
| UP-07 | Consent/interaction | 26 / 23 | Consent revoke→communication denial, interaction assignment, outcome, history; NOTE privacy. | Не смешивать consent с правом чтения; campaign post-MVP. |
| UP-08 | Contract/follow-up | 11 / 17 | Contract draft/revision/active/expiry/cancel, CRM-linked task и обратная связь при отмене. | F03; T00 disabled review intent не означает дефект. |
| UP-09 | Files | 18 / 4 | Stage→scan→attach→list/download→detach, rejection/restart/quarantine, owner ACL. | Не смешивать доступ к metadata и bytes, actual infrastructure отдельно. |
| UP-10 | Catalog | 8 / 3 | SKU/version/price/category/UOM→publish→archive/restore, usage guards, история. | Проверить catalog/offer/stock fences, bulk импорт только scope. |
| UP-11 | Storefront | 12 / 7 | Draft/publish/pause/resume, public QR/read, media and availability, stale offer. | Сверить public price/current snapshot, paused checkout denial. |
| UP-12 | FX | 2 / 27 | Policy/anchor/assessment/approval/revoke, budget, effective price, видимый outcome. | Historical ASSESSMENT_ONLY vs newer SYSTEM_AUTO: scope/revision review. |
| UP-13 | Receiving | 5 / 2 | Receipt, replay, stock movement/history, rejected item/location, unit basis. | Проверить ledger and independent before/after SQL. |
| UP-14 | Transfer/stocktake | 7 / 7 | Transfer legs, stocktake, reconciliation/as-of, archive/close races. | Проверить inventory+ORG and historical source; no direct balance CRUD. |
| UP-15 | Sales | 11 / 20 | Draft→checkout→confirm/reserve→query/status, cancellation, insufficient stock, snapshot. | Проверить full BUS journey, partial fulfillment not assumed. |
| UP-16 | QR checkout | 11 / 17 | Public QR→verified checkout→receipt→buyer order history; stale/hidden/unknown availability. | Public data advisory; verify explicit buyer proof and idempotency. |
| UP-17 | Negotiation | 3 / 2 | Offer negotiation turns/accept/reject/expiry, immutable quote→checkout. | Не создавать второй order engine; check seller/buyer conflict. |
| UP-18 | Pick/handover | 12 / 7 | Pick→READY→credential→handover, fail/expiry/retry, optional packaging. | Packaging scope separate; no fake finance or duplicate issue. |
| UP-19 | Cancellation | 2 / 2 | Cancel vs confirm/fulfill, release, history, user-visible cancellation outcome. | F03; CRM/TASK reconciliation policy remains separate. |
| UP-20 | Return | 6 / 2 | RMA→receipt→inspection→RESTOCK/DISPOSE/quarantine resolution, history. | No automatic money refund; actual owner disposition. |
| UP-21 | Buyer link/history | 15 / 11 | Verified link, revoke/dispute, seller/buyer history; payment status only where ledger authoritative. | F04: payment visibility not proven and post-MVP finance. |
| UP-22 | Task/calendar | 19 / 4 | Create/assign/complete/cancel, calendar/due/overdue, pending tasks after revoke. | Radar read and historical timing; reminder workflow separately admitted. |
| UP-23 | Metrics | 20 / 0 | Period/metric/scope selection, quality/coverage, lineage, replay/generation, read after activation. | F05: old INSIGHT absence claim stale; current INT contracts govern. |
| UP-24 | 360/ABC/XYZ | 0 / 25 | Customer and Warehouse 360, ABC/XYZ, compatible historical UOM/period, drilldown. | F06: verify actual composite view and scoped query; not inferred from individual metrics. |
| UP-25 | Conclusion | 94 / 19 | Observation/trend/anomaly/factor/cause, abstain, evidence and follow-up check. | F07: DecisionEligibility BLOCKED; no autonomous recommendations/action. |
| UP-26 | Signal/resolution | 0 / 31 | Task overdue and I01 inventory evaluation → read → escalation → resolution. | F08: I01 owner state candidate exists; Radar/EVT end-to-end not evidenced. |
| UP-27 | EVT rules/inbox | 0 / 11 | Create/get/revise/pause/archive → preview → simulate → qualified delivery/inbox/read. | F09: ACTIVE absent, list/search not found in checked facade, non-PLACED delivery excluded. |
| UP-28 | Reporting | 0 / 0 | Dataset → verified file → publish → catalog/download → revoked/superseded; schedule. | F10: pre-publication guard != publication, P4.2 remains prerequisite. |
| UP-29 | Audit/finance | 19 / 32 | Sanitized history, reconcile orders/stock/facts/finance, explain differences. | F04: negative finance invariant core, full ledger/payment post-MVP. |
| UP-30 | Marketing/subscription | 10 / 0 | Entitlement/quota/renewal and consent/campaign delivery status. | F11: post-MVP; no missing-capability verdict for excluded functions. |

## 3. Предметные findings (выборочная сверка источников)

Классы ниже различают ограничение текущего кода, плановый scope и отсутствие evidence. Ни один пункт не объявлен подтверждённым runtime-дефектом без воспроизведения.

| ID / UP | Тип | Проверенный anchor и фактическое наблюдение | Следующее действие |
|---|---|---|---|
| F01 UP-03 | PARTIAL_IMPLEMENTATION / DECISION_REQUIRED | [TenantMemberEnrollmentService](../../src/main/java/kz/rm/iam/TenantMemberEnrollmentService.java): invite/accept/list, ACTIVE OIDC user ID, только INVITED retry; [Identity R0](../spec/RM-IDENTITY-ORG-CRM-R0.md) содержит nonregistered target и отдельное приглашение. В данном facade нет cancel/decline/expiry. | Сверить approved scope, entity/DDL, email proof, role/tenant fences, не строить отдельный IAM. |
| F02 UP-04 | PARTIAL_IMPLEMENTATION / DECISION_REQUIRED | [TenantAccessStatusService](../../src/main/java/kz/rm/iam/TenantAccessStatusService.java) suspend/restore; OrganizationMembershipEntity LEFT, но проверенные enrollment/status facades не выполняют переход LEFT, existing membership блокирует новый invite. Member DTO только userId/role/status. | Полный writer audit, remove/leave/rejoin, tenant-local employee data ownership, transfer responsibilities, historical grants. Не удалять global account. |
| F03 UP-08/19/22 | BLOCKED_BY_SCOPE / EVIDENCE_GAP | [DisabledCrmCancellationReviewIntentPort](../../src/main/java/kz/rm/crm/DisabledCrmCancellationReviewIntentPort.java) T00 feature-OFF, не создаёт policy/obligation/notification. | Сохранить fail-closed; проверить existing CRM↔TASK reconciliation и feedback. Не считать no-op дефектом и не активировать без scope. |
| F04 UP-20/21/29 | BLOCKED_BY_SCOPE / CONTRACT_REVIEW | [SFC Finance](../spec/RM-SFC-FINANCE-R1.md): physical fulfillment/return не создают фиктивные платежи; full Finance post-MVP. CRM-U09 и CRM-SIM-091…095 содержат платежные ожидания. | Отделить operational history от payment evidence, проверить negative invoice delta; полная реализация только по CR. |
| F05 UP-23 | STALE_HISTORICAL_ANCHOR / EVIDENCE_GAP | BSR-INS-01/02 исторически утверждали отсутствие INSIGHT routes, тогда как source tree имеет MetricRegistry, L1/L2/L3, GenerationRebuildService. | Привязать bounded INT к действующему CR и PG доказательствам, не переписывать старую историю. |
| F06 UP-24 | EVIDENCE_GAP | Customer/Warehouse 360 и ABC/XYZ в [MVP INT scope](../spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md); поиск дерева по Customer360/Warehouse360/ABC/XYZ не нашёл явно названных Java-сервисов, что не доказывает отсутствия функционала в других сервисах. | Проверить фактические методы, metric/source admission, lineage, UX journey. |
| F07 UP-25 | BLOCKED_BY_SCOPE | [BusinessConclusionService](../../src/main/java/kz/rm/intelligence/BusinessConclusionService.java): DecisionEligibility только BLOCKED, constructor rejects other value; returns evidence and findings. | Квалифицировать выводы и abstain; отдельный допуск любого automatic action. |
| F08 UP-26/27 | PARTIAL_IMPLEMENTATION / EVIDENCE_GAP | [InventorySignalService](../../src/main/java/kz/rm/inventory/InventorySignalService.java) qualification property rm.inventory.i01-qualification.enabled; declareNewSkuBasis/configure/evaluate, persistent state + transition. [I01 spec](../spec/RM-RADAR-EVT-INVENTORY-R1.md) требует authorized Radar read и EVT after admission; [EventDispatcher](../../src/main/java/kz/rm/evt/EventDispatcher.java) принимает только SALES ORDER_PLACED v2. | Не заявлять I01 отсутствующим; проверить candidate source and transitions, actual Radar read and consumer path; no activation until gates. |
| F09 UP-27 | PARTIAL_IMPLEMENTATION / BLOCKED_BY_SCOPE | [EventPolicyService](../../src/main/java/kz/rm/evt/EventPolicyService.java): create/revise/transition/get, DRAFT/PAUSED/ARCHIVED, ACTIVE deliberately absent; list/search не обнаружены в проверенном facade; [NotificationInboxService](../../src/main/java/kz/rm/evt/NotificationInboxService.java) list/markRead qualification only. | IE-06 draft vs delivery separation, rule list query inventory, stable dedup, fresh audience. No external transport. |
| F10 UP-28 | BLOCKED_BY_SCOPE / EVIDENCE_GAP | [ReportFilePublicationGate](../../src/main/java/kz/rm/files/ReportFilePublicationGate.java) explicitly pre-publication guard, no publication/download API; [Reporting integration](../spec/RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md) P4.2 prerequisite. | No fabricated REPORT_PUBLISHED; verify actual owner publisher after gates, catalog and authorized open. |
| F11 UP-30 | BLOCKED_BY_SCOPE | [SFC Marketing](../spec/RM-SFC-MARKETING-R1.md), [SFC Subscription](../spec/RM-SFC-SUBSCRIPTION-R1.md): post-MVP; source tree contains CampaignState, PlanEntitlement, not proof of full workflow. | No expansion, retain links as scope candidates. |

## 4. Необоснованные/условные потребители и повторение функций

Не найдено доказанного orphan service только по этому проходу. Reverse inventory R1.0B обязателен, включая Spring conditional beans, scheduled callers, owner ports, dynamic dispatch, tests and configuration. Кандидаты на проверку: InventorySignalService.evaluate (qualification-only vs Radar reader/EVT), BusinessConclusionService.concludePattern/concludeFactors (manual read vs signal/action consumers), ReportFilePublicationGate.admit (owner publication orchestration), EvtWorkerDiscoveryService/dispatcher (admitted invocation and delivery), DisabledCrmCancellationReviewIntentPort (явный disabled implementation, не orphan). Для каждого найти production consumer, test-only caller, feature flag, valid infrastructure purpose, или подтвердить orphan. Не удалять эти классы.

9 групп пересечений записаны в crosswalk с точными source keys и причинами. Это повторение формулировок/покрытия, а не доказанное дублирование runtime-функций. Проверить общность инвариантов, actor/inputs, transition/effect и variant; aliases не сливать автоматически. Особенно BUS-TASK-02 и BSR-TASK-02 не эквивалентны. Не создавать второй Sales/order engine, второй metric engine в Radar или новый EVT transport.

## 5. Приоритет дальнейшей сверки

1. P0 audit: UP-03/04, membership lifecycle и последствия revoke/offboarding для CRM/TASK/warehouse/EVT. F01/F02 — scope/contract и writer inventory, не автоматическая реализация.
2. P0 audit: UP-15/16/18/19/20, actual service chains, reserve/fulfill/return invariant, historical price and negative finance.
3. P0 audit: UP-23/26/27/28, generation→signal→rule→inbox, I01 state and no duplicate, report publication, fresh authorization. Учитывать действующие IE/Radar/Reporting gates.
4. P1 audit: UP-06…14,21,22,24,25,29: пользовательский read, search/filter/history, state transitions and feedback.
5. UP-30 and full Finance: scope review only, post-MVP unless owner CR.

## 6. Остаток R1.0A и переход к R1.0B

R1.0A record classification выполнена; полный semantic approval НЕ завершён: очередь 118 исходных документов перечислена в crosswalk без ложного статуса reviewed; 30 семейств имеют initial journey/feedback review, не исчерпывающие step-by-step variants. Для semantic closure пройти document requirements и каждый variant по normative precedence, adjudicate alias groups, явные scope decisions и unmatched documentary requirements. R1.0B static actual graph: inspect all production entrypoints, repositories/SQL/DDL, feature flags, outbox, consumers; validate reverse coverage and explicit user outcome with source anchors; не выводить missing/duplicate service только по названию. Сначала сверить frozen candidate, exact SHA and existing DAG. Ни тесты, ни production qualification не запускались; no new runtime or release gate. Production HOLD.

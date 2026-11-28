# RM-SFC-CRM-R1 — CRM — клиенты, контакты и взаимодействия

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит начат; source review частичный, runtime NOT_RUN. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Клиенты, контакты, взаимодействия, buyer link и история.

## 2. Нормативы и исходные данные
- [RM-SFC-CRM-JOURNEY-CROSSWALK-v1.json](RM-SFC-CRM-JOURNEY-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сверить все шесть BSR с методами, CAS, архивом, согласиями, PII и двойным grant; не выводить связь по email.

### Обязательные базовые BSR (6)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-CRM-01 | Customer contact interaction and contract persisted tenant scoped | Нужны PERSON и COMPANY, same-name без merge, независимые encrypted/foreign-row oracles. |
| CORE-CRM-02 | Two updates with same version, search empty/bounded/filter → one correct version, no foreign rows | Старая привязка к readonly interaction не доказывает customer/contact CAS и поиск. |
| CORE-CRM-03 | Archive customer/contract × open order creation both orders → approved policy, order snapshot retained | Старая привязка к consent ошибочна; заказ связан с IAM buyer, не прямо с CRM customer/contract; нужен контракт архивации и hash заказа. |
| CORE-CRM-04 | Record interaction→assign→nextAction→complete; repeated request and inactive assignee → correct history | Старая привязка к архиву не покрывает record/assign/nextAction/complete; проверить каждый шаг и history. |
| CORE-CRM-05 | Explicit verified buyer link is required to expose order history | Проверить оба независимых CRM_READ/SALES_ORDER_READ и отсутствие infer-by-email; source test body не заменяет run. |
| CORE-CRM-06 | Dispute and revocation hide seller order history without mutating ledger | Последовательный dispute supporting; confirm × revoke не равен orderHistory × revoke; read linearization отдельно. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## История перенесённых работ

Исторические записи перенесены дословно из [исходного ТЗ на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Статусы относятся к указанному в каждой записи моменту; актуальный статус находится в начале этого файла.

## SFC-R1.0B.2B.2 — CRM/IAM/ORG journey crosswalk
[CRM journey crosswalk](RM-SFC-CRM-JOURNEY-CROSSWALK-v1.json), reviewed dd65bb44c6fd27d09083555e132fd484be25511a: 99 source simulations, 12 journeys, 45 related R3 requirements, 11 operation groups, 23 explicit journey-to-R3 source references and six reconciliation findings. Candidate variants and semantic links need owner method/SQL review; zero merged IDs or new PASS. Preserve scope and regression, Reporting priority, Radar F2H deferred. Next B.2B.3 commerce/inventory/QR and remaining domain sections. No runtime/CI change.

## 5. Инкремент CRM-SFC-01 — 2026-11-28

Baseline `40621bb12a067a239f7c4b564f090ffd5f562a8e`. Сохранить независимость от параллельных IAM/ORG и существующие границы CRM; production code не менялся.

| BSR | Факты исходного аудита и оставшаяся квалификация |
|---|---|
| CORE-CRM-01 | CrmCustomerService.createPerson/createCompany/addContact, CrmContractService.create, CrmInteractionService.record; отдельные tenant predicates и PII gates. Найдены CrmR1aQualificationTest.personAndContactSecretsStayEncryptedAndReloadAcrossInstance, tenantIsoR1CustomersContactsJPAFiltersCountsAndAllPagesRemainScoped, CrmInteractionQualificationTest.crmSvc01CustomerContactInteractionAndContractJourneyPersistsAcrossReads. Полная матрица PERSON/COMPANY, same-name и независимые oracle ещё не проверены. |
| CORE-CRM-02 | updateCompany/updatePerson выполняют tenant/status/version CAS; updateContact locks parent→contact; CrmSearchService.customers/contacts требуют отдельные CRM_READ/CRM_PII_READ. Есть contact CAS, contract CAS и search tests; остаётся customer CAS race и полный review ограничений/фильтров. |
| CORE-CRM-03 | archiveCustomer сериализуется по customer row и проверяет ACTIVE contract; contract activation проверяет ACTIVE customer. Order связан с IAM buyer, не customer FK. CrmBuyerLinkService.orderHistory исключает ARCHIVED customer. Не менять архивную политику без разрешения нормативного вопроса; нужен реальный checkout в обоих порядках и immutable order snapshot oracle. |
| CORE-CRM-04 | record/assignResponsible/setNextAction/complete/cancel/history присутствуют; request-key, version, parent status guards. Найдены lifecycle, replay, stale mutation, обе стороны terminal/archive races и assignee suspension tests. Требуется полный body/evidence review. |
| CORE-CRM-05 | orderHistory требует CRM_READ и SALES_ORDER_READ, CONFIRMED link, ACTIVE customer/buyer, tenant predicates и limit 1..100; не выводит связь по имени/email. Добавлен crmSfcOrderHistoryRequiresBothGrantsAndExplicitCustomerLink: CRM-only→deny; both→exact tenant order; unlinked same-name→empty; SALES-only→deny. Это не доказательство совпадения email. |
| CORE-CRM-06 | orderHistory повторно проверяет link/customer в финальном SELECT после account SHARE lock. При READ COMMITTED точка чтения — финальный statement snapshot, не момент доставки ответа. Добавлены postgresCrmSfcHistoryAcrossConcurrentBuyerRevocation и postgresCrmSfcHistoryAcrossConcurrentBuyerDispute: независимая read до commit изменения видит прежнее committed состояние; свежая read после commit — empty; order fields/version, counts status events/reservations и link history сохраняются. Синтетический order без фактического ledger движения: не заменяет полноценный ledger hash на реальном checkout/fulfillment. |

### 5.1 Доработки и admission

Изменён только существующий CrmBuyerLinkQualificationTest (3 теста) и настоящее ТЗ. Проверка использует verified actor, реальные grant/revoke и PostgreSQL concurrency barriers. Новых ТЗ, workflow, production методов и canonical IDs нет.

Нужны фактические JUnit XML для данного SHA, отсутствие skipped в обязательных PG-тестах, полная сверка CORE-CRM-01–04 и email-negative/real-order ledger для CORE-CRM-05–06. Норматив CORE-CRM-03 остаётся открытым. На baseline workflows были в очереди, runtime evidence отсутствовало; новых PASS не присваивать. **Статус: 0/6 QUALIFIED, NOT_RUN.**

## 6. Инкремент CRM-SFC-02 — 2026-11-28

Baseline `7b889eb663319dd131c38b6d97ced4f7027d31f3`. На момент проверки 27 workflow queued, включая [Domain PG](https://github.com/alimbetov/RM/actions/runs/46154061215), [Buyer Link PG](https://github.com/alimbetov/RM/actions/runs/46154061300), [Exact-SHA](https://github.com/alimbetov/RM/actions/runs/46154061261). Runtime evidence отсутствует.

- CORE-CRM-01: проверены тела personAndContactSecretsStayEncryptedAndReloadAcrossInstance, crmR13CustomerLifecycleEncryptionAuditAndTenantIsolation, crmSvc01CustomerContactInteractionAndContractJourneyPersistsAcrossReads. Existing tests проверяют encrypted email/name, readback, COMPANY journey, tenant separation; добавлены same-name PERSON/COMPANY и независимые ciphertext/foreign-row oracles в CAS tests. Полный PERSON journey с договором/взаимодействием остаётся отдельной проверкой.
- CORE-CRM-02: подтверждены SQL CAS в updateCompany/updatePerson и атомарный secret+event update в той же TX; просмотрены contact CAS и bounded search tests. Добавлены postgresSfcPersonSameVersionWritesOneEncryptedWinner / postgresSfcCompanySameVersionWritesOneMetadataWinner: две независимые TX, контролируемый порядок commit, один успешный writer, stale loser, metadata version, secret version, единственное history event, same-name identities, foreign tenant isolation, scoped search. PERSON plaintext отсутствует в проверяемом metadata/secret payload; криптографическая корректность дополнительно опирается на действующие AAD tests.
- CORE-CRM-03: archiveCustomer и contract activation используют общий customer FOR UPDATE fence. Добавлены postgresSfcContractActivationWinsAgainstCustomerArchive / postgresSfcCustomerArchiveWinsAgainstContractActivation: оба порядка, точная причина rejection, конечный customer/contract status и счётчик revisions/events. Это квалификация CRM contract/customer race, не замена archive×real checkout. Нормативная граница open order остаётся HOLD.
- CORE-CRM-04: просмотрены тела interactionLifecycleIsIdempotentTenantScopedAndHistoryImmutable, crmSvc01CustomerContactInteractionAndContractJourneyPersistsAcrossReads, crm99ForeignAndSuspendedAssigneeProduceZeroInteractionSideEffects. record/replay/conflict/assign/nextAction/complete/stale/foreign/suspended и четыре события имеются; дублирующие тесты не нужны. Требуется runtime и проверка concurrent variants.
- CORE-CRM-05/06: тесты предыдущего инкремента сохранены; осталось real same-email checkout без inferred link и полноценный snapshot/ledger после archive/dispute/revoke. Синтетический orderSnapshot из CRM-SFC-01 не является полным ledger oracle.

Изменены только существующий CrmR1aQualificationTest (4 PG tests) и это ТЗ. Production code/gates/IAM/ORG не изменены; подтверждённых production defects по просмотренным участкам нет. Компиляция и PG runtime новых тестов не подтверждены. **0/6 QUALIFIED; NOT_RUN, CORE-CRM-03 normative HOLD.**

## 7. Инкремент CRM-SFC-03 — Commercial History & Identity Integrity

Baseline `5ae2189725d34ca0a78515f00d6be982b3d12a47`; 24 workflows queued, [Domain PG](https://github.com/alimbetov/RM/actions/runs/46154224104), [Exact-SHA](https://github.com/alimbetov/RM/actions/runs/46154224021). Runtime evidence отсутствует.

- CORE-CRM-01: новый crmSfcPersonContactInteractionContractJourney дополняет существующий COMPANY journey: PERSON, контакт, replay/complete interaction, ACTIVE contract, history, same-name и tenant isolation, encrypted name и отсутствие plaintext label.
- CORE-CRM-05: устранён подтверждённый дефект **тестового oracle** в crmSfcOrderHistoryRequiresBothGrantsAndExplicitCustomerLink: после enforced RBAC owner не получает implicit functional permissions; проверка owner deny и повторный явный grant сотруднику вместо неправомерного owner read. IAM production code не менялся.
- CORE-CRM-03/05/06: два новых PG service journeys postgresSfcRealCheckoutBeforeArchivePreservesCommercialLedger / postgresSfcArchiveBeforeRealCheckoutPreservesCommercialLedger. Реальный catalog→storefront→stock receipt→checkout→email proof→explicit buyer link→confirm→fulfill, CRM contact и checkout с тем же email; отсутствие link до явного consent. Два последовательных порядка archive и нового PLACED checkout, ACTIVE contract блокирует archive, CLOSED contract не переписывает commerce. Restore, dispute и revoke проверены с целевыми history assertions. SHA-256 oracle по полным tenant rows восьми source tables: sales_order, sales_order_line, sales_order_status_event, sales_checkout_receipt, inv_stock_balance, inv_stock_reservation, inv_reservation_event, inv_stock_movement; length framing и deterministic ordering. Реальные ledger receipt/fulfillment, а не пустая synthetic fixture.
- Ограничения: synthetic OIDC actor и чтение тестового challenge из DB не являются external OIDC/mail E2E; PG test class использует действующий default service profile, strict MVP проверяется отдельно существующим набором; два последовательных порядка не доказывают concurrent archive×checkout, hash не охватывает downstream analytical projections. Норматив допустимости archive при открытом заказе предложен на основе текущего разделения CRM и SALES, но не утверждён владельцем: CORE-CRM-03 CONTRACT HOLD. Production behavior не изменён.
- CORE-CRM-02/04 и concurrent read/dispute/revoke: существующие tests сохранены. Следующий шаг — проверить реальный JUnit XML, отсутствие skipped и точный SHA, исправить только воспроизведённые defects. **CRM 0/6 QUALIFIED, runtime NOT_RUN.**

Новых ТЗ, production методов или CI gates не создано.

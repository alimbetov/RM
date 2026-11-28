# RM-SFC-ORG-R1 — Organization — организации и локации

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** SFC-аудит начат; source review и расширение тестов, runtime qualification NOT_RUN. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Жизненный цикл организации и складских локаций; статус, закрытие, остатки.

## 2. Нормативы и исходные данные
- [RM-TENANT-CRUD-COMPLETION-R1.md](RM-TENANT-CRUD-COMPLETION-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сверить INACTIVE против CLOSED, допуск новых операций и сохранение существующего остатка; конкурентные transfer/confirm/close.

### Обязательные базовые BSR (2)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-ORG-01 | An active warehouse cannot be deactivated after reserved stock commits | Разделить INACTIVE с остатком и CLOSED без остатка; нормативное расхождение §12.3. |
| CORE-ORG-02 | Deactivation first prevents later stock reservation | Дополнить остальные пары transfer/confirm/close из того же класса; сохранить остаток при законной деактивации. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## 5. Инкремент ORG-SFC-01 — 2026-11-28

Baseline исходного аудита: `d816a3959d31a16e8afbde5a90b7abf68b1adcb6`. Параллельная работа с IAM-G01–G05: изменения только в ORG-тестах и данном ТЗ; IAM production code, общие gates и новые спецификации не затрагиваются.

### 5.1 Исходная реализация и установленные факты

| Метод / граница | Факт по исходному коду |
|---|---|
| OrganizationLocationService.create/update | TenantAuthorization.requireForCommand до обращения к location/GEO; KATO guard, CAS, audit в транзакции |
| OrganizationLocationService.transition/locked | tenant-qualified PESSIMISTIC_WRITE, проверка expectedVersion, CLOSED terminal; INACTIVE допускает физический остаток; CLOSED запрещён при остатке или активном обязательстве |
| InventoryLocationUsagePort.blockers | MANDATORY, tenant_id + location_id для каждого EXISTS; проверка on_hand, reserved, ACTIVE reservation, OPEN stocktake |
| OrganizationLocationRepository.lockByWorkspaceIdAndId | Tenant predicate + pessimistic write fence |
| OrganizationLocationLifecycleQualificationTest | stockBearingWarehouseCanPauseButCannotCloseUntilLawfulWriteOff; reservationsAndOpenStocktakeBlockDeactivation; KATO, cross-tenant, rollback, stale version |

### 5.2 BSR — доказательства по исходникам, не результаты исполнения

- CORE-ORG-01: postgresConfirmedOrderWinsThenDeactivationIsBlockedByReservation проверяет CONFIRMED, одну ACTIVE reservation, reserved=3, on_hand=10, ACTIVE и отсутствие audit деактивации. Lifecycle test проверяет независимый reserved balance и OPEN stocktake.
- CORE-ORG-02: postgresDeactivationWinsThenNewConfirmationRollsBackToPlaced проверяет PLACED, нулевой reserve и отсутствие CONFIRMED event. postgresCommittedTransferWinsAndPauseRetainsPhysicalLedgerConservation / postgresPausedTargetWinsThenTransferCannotCreateAnyLeg проверяют обе стороны transfer. postgresReceiptWinsThenDeactivationWaitsAndPreservesPostedMovement / postgresDeactivationWinsThenReceiptCannotInitializeOrPost проверяют обе стороны receipt.
- Добавлены в существующий OrganizationLocationR11ConcurrencyQualificationTest два PG-теста: postgresCloseWinsAgainstConcurrentReactivation / postgresReactivationWinsAgainstConcurrentClose. Проверяются competing lifecycle transitions с одинаковым expectedVersion, stale loser, единственная смена версии и audit, terminal CLOSED с отказом новых receipt/transfer без ledger/balance эффектов; успешный receipt после победившей реактивации.
- Выявлен пробел квалификации конкурентного CLOSED/reactivate, а не доказанный production defect. Production behavior не изменён.
- BSR-DEC-01 (§12.3): сохраняется CONTRACT_CONFLICT/HOLD до решения владельца норматива о формулировке zero stock stranded on inactive warehouse. Предлагаемый oracle: сохранение остатка при INACTIVE, отсутствие новых операций, нулевой остаток только для CLOSED. Без изменения production behavior и без фиктивного списания.

### 5.3 Остаток работ и admission

1. Проверить полный список входов Inventory/Sales и их tenant/location lock ordering, включая strict MVP warehouse admission, отмену/fulfill, stocktake, replay и поздние операции.
2. Проверить SQL invariants и отрицательные сценарии двух tenant, разрешения, статус пользователя/tenant/membership; после IAM-G01–G05 повторить интеграционную квалификацию.
3. Выполнить оба ORG qualification suites на реальном PostgreSQL с эффективными настройками, проверить отсутствие skipped обязательных тестов, сохранить exact-SHA evidence и фактический счётчик результатов. H2 не является доказательством конкурентной квалификации.
4. После подтверждения нормативного решения обновить canonical traceability и gap register без изменения канонических ID.
   
**Фактический статус:** source review частичный; 2 новых теста добавлены в данном инкременте, компиляция/исполнение не подтверждены; CORE-ORG-01/02 NOT_RUN, BSR-DEC-01 HOLD; квалифицированных BSR 0/2. SHA инкремента определяется Git history данного файла.

## 6. Инкремент ORG-SFC-02 — 2026-11-28

Baseline: `8546ab6bd60cb513845419c77f541868e8d61c80`. Вертикальный/горизонтальный source review (не runtime qualification).

| Граница | Результат проверки |
|---|---|
| InventoryMovementService.adjust / StockEligibility.requireReceivable | request replay до нового admission; новая запись требует ACTIVE WAREHOUSE, PG FOR SHARE по workspace_id/id, затем SKU и stock row; replay не создаёт повторного движения |
| InventoryTransferService / requireTransferWarehouses | обе ACTIVE location в UUID-порядке, затем SKU и balance rows; транзакция на обе ledger legs |
| InventoryReservationService.reserve / SalesInventoryCommandService.confirm | order FOR UPDATE, new reservation требует ACTIVE location и published SKU, state/event/stock в одной TX; retry ACTIVE reservation не добавляет новую запись |
| InventoryReservationService.transition / Sales cancel/fulfill | order→stock→reservation, guarded ACTIVE→terminal; освобождение/fulfillment не создаёт новых обязательств. ORG guard видит committed reserved/ACTIVE reservation и не допускает pause до их закрытия; возможный отказ деактивации при ещё незавершённой транзакции безопасен |
| InventoryStocktakeService.start/post/count/cancel | start/post через StockEligibility; OPEN stocktake препятствует деактивации; count/cancel требуют OPEN header; terminal replay не создаёт нового stock movement |
| WarehouseStaffScopeService.requireAssigned | strict MVP location FOR SHARE→scope FOR SHARE; active assignment + ACTIVE warehouse, tenant predicate; отсутствие assignment не раскрывает статус локации; не изменяем IAM |
| SalesReturnPhysicalService.post / ReturnInventoryPostingPort | вызывающий сервис требует active warehouse assignment; restock проходит movement admission; quarantine отдельный non-sellable ledger. Допустимость CLOSED при ненулевом quarantine не следует из CORE-ORG-01/02: отдельный cross-module вопрос, не меняем return policy без нормативной сверки |

### 6.1 Расширение существующей strict MVP квалификации

В `MvpServiceWarehouseAdmissionQualificationTest` добавлены два теста (оба входят в существующий W2–W5 PostgreSQL workflow по имени класса):
- `mvpW3OrgCancellationReleasesCommitmentButPreservesPhysicalStock`: confirm с резервом 2 → запрещён pause → cancel/replay → reserved=0, on_hand=10 → pause → новая confirm отклонена, PLACED/без резерва и CONFIRMED event → close с остатком отклонён. Второй tenant: отказ чужого ID и чужого tenant, независимые остаток, audit и ledger.
- `mvpW3OrgFulfillmentDrainsCommitmentAndPermitsTerminalClose`: confirm с резервом 10 → запрещён pause → fulfill/replay → FULFILLED, on_hand=reserved=0, единственное движение −10 → pause → close, обе стадии запрещают новую confirm; version и audit строго однократны.
- Strict properties остаются включёнными, реальные verified actors, warehouse assignment, tenant-scoped SQL oracles; расширены только fixture permissions для ORG. Initial fixture balance уже создавался SQL; это тест lifecycle, не полная реконструкция исторического ledger.
- Production defect по просмотренным путям не подтверждён; production code и CI gates не изменены.

### 6.2 Runtime admission и ограничения

На момент проверки baseline `8546ab6bd60cb513845419c77f541868e8d61c80`:
- [Domain Security and PostgreSQL Qualification](https://github.com/alimbetov/RM/actions/runs/46153632075) — pending.
- [MVP W2-W5 strict PostgreSQL](https://github.com/alimbetov/RM/actions/runs/46153632262) — queued.
- [Exact-SHA Qualification Admission](https://github.com/alimbetov/RM/actions/runs/46153632138) — queued.

Оба новых теста включаются существующим strict workflow; он требует отсутствие failure/error/skipped во всех полученных testcases. Full domain PostgreSQL запускает mvn clean verify и публикует surefire XML. По SHA данного инкремента необходимо подтвердить presence и PASS всех целевых методов, не ограничиваться зелёным названием workflow. Старые run IDs не доказывают новую ревизию. Обязательны PG evidence для CORE-ORG-01/02, новые close/reactivate races, strict lifecycle, нормативное решение BSR-DEC-01 и повторная интеграционная проверка после IAM. Состояние: NOT_RUN по новой ревизии, 0/2 QUALIFIED; не объявлять GREEN до фактических результатов.

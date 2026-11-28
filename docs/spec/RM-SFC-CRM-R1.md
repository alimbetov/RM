# RM-SFC-CRM-R1 — CRM — клиенты, контакты и взаимодействия

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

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

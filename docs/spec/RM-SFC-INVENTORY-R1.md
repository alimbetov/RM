# RM-SFC-INVENTORY-R1 — Inventory — складской учёт

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Движения, резервы, трансфер, stocktake, reconciliation.

## 2. Нормативы и исходные данные
- [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Независимые stock/ledger oracles, retry/transfer/stocktake, pagination и tenant isolation.

### Обязательные базовые BSR (2)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-INV-01 | Same request key stock posting records one movement | Один same-key movement не покрывает transfer/stocktake; расширить реальные команды и ledger baseline. |
| CORE-INV-02 | Reserved on hand ledger conserves quantities under concurrent checkout and reconciliation | Отличать per-page REPEATABLE_READ и durable cursor от tenant-wide immutable snapshot; foreign/empty/end cases. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## 5. Inventory business-state monitoring — planned integration
[RM-RADAR-EVT-INVENTORY-R1](RM-RADAR-EVT-INVENTORY-R1.md) defines read-only monitoring of available stock, reservation age, stocktake and slow/excess stock. No owner mutation, BSR or runtime admission change.

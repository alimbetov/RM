# RM-SFC-RETURNS-R1 — Returns — возвраты

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Claim, review, reception, quarantine, inspection, RESTOCK/DISPOSE.

## 2. Нормативы и исходные данные
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сверить capacity и ledger, физическую приёмку, конкуренцию disposition, crash/replay и неизменность исходного заказа.

### Обязательные базовые BSR (5)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-RET-01 | Return claims cannot exceed quantity in immutable completed handover | Capacity учитывает все незакрытые claims кроме REJECTED/CANCELLED_BY_BUYER; проверить состояния и independent sum. |
| CORE-RET-02 | Only authorized staff reviews and approves return with durable evidence | Review не равен physical reception; proof issue/consume, wrong warehouse, replay и no early stock. |
| CORE-RET-03 | Receipt inspection and restock link one returned quantity to one stock movement | Связать RESTOCK movement по posting.movement_id; QUARANTINE отдельный ledger, WRITE_OFF без sellable credit. |
| CORE-RET-04 | Concurrent quarantine resolution in both orders → one resolution/conserved qty | Старая проверка disposition не доказывает resolution race; проверить два заданных порядка RESTOCK/DISPOSE и immutable original. |
| CORE-RET-05 | Repeated physical returns cannot post a second restock movement | Two-JVM duplicate не заменяет crash; добавить reception duplicate и исходный COMPLETED hash. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

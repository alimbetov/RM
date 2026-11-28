# RM-SFC-CATALOG-R1 — Catalog — номенклатура и цены

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
SKU, границы цен и количества, ревизии, публикация, жизненный цикл.

## 2. Нормативы и исходные данные
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Проверить owner catalog, price history и immutable accepted order; конфликты со stocktake/витриной.

### Обязательные базовые BSR (3)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-CAT-01 | Published product SKU and price are tenant qualified | Дополнить точные price/quantity bounds, invalid currency и negative zero-effect oracles. |
| CORE-CAT-02 | Catalog version CAS prevents stale price revision and cross tenant write | Catalog CAS сам по себе не доказывает коммерческую цену; проверить обе истории и old-order hash при drift. |
| CORE-CAT-03 | Active sellable SKU cannot be archived across concurrent offers | В том же классе есть receipt-first; stocktake race и обе стороны всех конфликтов требуют отдельной привязки. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

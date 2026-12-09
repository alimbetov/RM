# RM-SFC-FINANCE-R1 — Finance — финансовые инварианты

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Базовый BSR: отсутствие фиктивных платежей/возвратов денег при физическом fulfillment/return. Полный Finance post-MVP.

## 2. Нормативы и исходные данные
- [RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md](RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Проверить нулевую дельту invoice и отсутствие PAID/REFUNDED, не реализовывать платёжный контур без CR.

### Обязательные базовые BSR (1)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| BSR-FIN-01 |  | crm.fin_invoice уже есть, но negative finance oracle в handover/return ещё надо привязать; packaging test только supporting. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).


## Owner decision 2026-12-09 — scoped Finance MVP

[CR-MVP-FINANCE-FOCUS-01](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md) supersedes the prior full deferral only for [RM-FINANCE-MVP-FOCUS-R1](RM-FINANCE-MVP-FOCUS-R1.md). Preserve BSR-FIN-01 negative finance invariant and historic BSR-FIN-02 classification until explicit variant reconciliation; no PASS inferred. New FIN-01..04 require independent evidence and exact-SHA admission. Production HOLD.

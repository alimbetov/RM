# RM-SFC-TASKS-R1 — Tasks — задачи

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Follow-up, выполнение, история, отзыв доступа.

## 2. Нормативы и исходные данные
- [RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md](RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сохранить BUS-TASK-01/02 addendum как отдельные варианты; проверить CRM cancellation × completion, T00 и reconcile без автоматической отмены.

### Обязательные базовые BSR (2)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| BSR-TASK-01 |  | BUS-TASK-01 сохраняется как alias-support, не новый CORE; связать followup и весь lifecycle в BUS-J1. |
| BSR-TASK-02 |  | BUS-TASK-02 про revoked execute не эквивалентен CRM cancellation × TASK complete; T00 snapshot и явный reconcile без auto-cancel. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

BUS-TASK-01 и BUS-TASK-02 сохраняются как addendum, без увеличения 59 базовых BSR.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

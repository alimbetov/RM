# RM-SFC-PICKING-R1 — Picking / Handover — комплектация и выдача

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Комплектация, ready, proof issue/preview/consume, выдача.

## 2. Нормативы и исходные данные
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Проверить количество, складской scope, proof lifecycle, exact once debit, оба commit order и crash recovery.

### Обязательные базовые BSR (5)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-PICK-01 | Order preparation requires full reserved pick before READY without stock debit | Полный pick/ready/no early debit есть как кандидат; сохранить отдельный incomplete-pick отрицательный oracle. |
| CORE-PICK-02 | Buyer issues credential; scoped staff previews; foreign/expired deny | Старая привязка к preparation не доказывает issue/preview; wrong warehouse/expiry и zero IO/stock отдельно. |
| CORE-PICK-03 | Only verified buyer can issue fresh one time pickup proof | Issue-only не доказывает debit; reissue через issue с новым ключом; старый proof, replay и unique receipt. |
| CORE-PICK-04 | Multiple simultaneous pickup scans produce one stock debit | Двухпоточный scan не равен two-JVM; добавить revoke-first и handover-first, account и permission variants. |
| CORE-PICK-05 | Crash after commit and lost response cannot cause second stock debit | Реальные Runtime.halt workers существуют; отдельно SQL fault при receipt/credential и run logs с кодами выхода. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

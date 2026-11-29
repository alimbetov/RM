# RM-SFC-SALES-R1 — Sales — заказы

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Checkout, order lifecycle, подтверждение, отмена, fulfillment, резерв, защита proof-required.

## 2. Нормативы и исходные данные
- [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md)
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Проверить verified facade, idempotency, multi-line rollback, hot SKU, оба порядка конкурентных переходов, денежные инварианты.

### Обязательные базовые BSR (10)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-SAL-01 | Single seller checkout uses immutable accepted price and SKU snapshot | Сквозной happy path из старой карты не доказывает конфликт ключа; отдельно lost response и process restart. |
| CORE-SAL-02 | Price/pause change×checkout both orders → acknowledged version or reconfirm, no new order on deny | Старая привязка к duplicate checkout не покрывает stale price/pause; отдельно verified QR и обычный route. |
| CORE-SAL-03 | Full reserve only after seller confirmation | Кандидаты вызывают внутренние методы; нужен verified facade, multi-line snapshot и один склад в strict mode. |
| CORE-SAL-04 | Insufficient stock rolls back all reservations and status | Shortage/outer rollback не равны hard crash; подтвердить last-line failure и отсутствие всех success-эффектов. |
| CORE-SAL-05 | Two orders compete for last units and reversed SKU ordering → no oversell/deadlock leak | Старая проверка fulfillment не является hot-SKU race; нужны управляемые schedules и отрицательные ledger oracles. |
| CORE-SAL-06 | Cancel×confirm and cancel×fulfill both orders → one valid final state/release/debit | Старая привязка к permission deny ошибочна; random race не заменяет оба заданных порядка cancel × confirm/fulfill. |
| CORE-SAL-07 | Cancellation before pick releases once and retries idempotently | Есть последовательный picked-deny; не найден самостоятельный детерминированный pick × cancel в обоих порядках. |
| CORE-SAL-08 | Proof-required QR order cannot use generic fulfillment | SQL fixture proof-mode допустим для локального fence; полный путь должен создавать mode через verified QR checkout. |
| CORE-SAL-09 | Generic fulfill×secure pickup both orders → exactly one legal debit with proof | Старая привязка к BUS happy path неверна; double-scan не заменяет generic fulfill × secure pickup на одном заказе. |
| CORE-SAL-10 | Warehouse grants A not B; revoke × each confirm/prepare/fulfill both orders | Старая привязка к picked cancel неверна; квалифицировать strict flag и оба revoke orders для каждой операции. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

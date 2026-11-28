# RM-SFC-QR-R1 — QR Commerce — QR-покупка и переговоры

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
QR issuance/revocation, public media, региональная подсказка, verified checkout, price proposal.

## 2. Нормативы и исходные данные
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Проверить public/private separation, price revision CAS, request conflict, replays, запрет email-first и отсутствие раннего резерва.

### Обязательные базовые BSR (7)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-QR-01 | Published product QR remains stable and reflects authoritative offer price | Стабильный reprint недостаточен; два revoke × checkout schedules и exact committed replay. |
| CORE-QR-02 | Hidden unpublished and revoked references never expose public card | Старая привязка проверяет visibility без bytes; negative storage invocation и public derivative отделить от original. |
| CORE-QR-03 | Available/partial/unknown region preview including empty → advisory only | Старая привязка к private order read не относится к regional advisory; проверить zero reservation и отсутствие warehouse leakage. |
| CORE-QR-04 | List price checkout requires active verified buyer and exact price/version | Основной entrypoint checkoutVerified; email-first checkout по умолчанию закрыт; price race отдельно. |
| CORE-QR-05 | Buyer and seller alternate valid bargaining turns and persist agreement | Добавить точную привязку reject, self-accept, request conflict и конкурентный revision CAS. |
| CORE-QR-06 | Accepted quote creates an immutable priced order with buyer identity | Accepted happy path не доказывает разные ключи/namespace/restart; scope receipt tenant+key, quote uniqueness отдельно. |
| CORE-QR-07 | Expire/withdraw/revoke/suspend×checkout both orders, exact cutoff → winner only | Старая привязка к double consumption ошибочна; для expire/withdraw/QR revoke/suspend нужны свои состояния и оба порядка. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

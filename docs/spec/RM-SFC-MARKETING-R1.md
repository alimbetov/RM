# RM-SFC-MARKETING-R1 — Marketing — post-MVP

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
За границей текущего MVP без явного CR.

## 2. Нормативы и исходные данные

- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Не начинать реализацию и не считать отсутствие отдельного BSR дефектом.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).


## Owner roadmap decision 2026-12-03
Advertising campaigns are an explicit future product target. Marketing owns campaign intent, segments and campaign lifecycle; CRM owns contact/consent and suppression; EVT owns rule execution and notification delivery orchestration. Reuse approved provider adapter when admitted. Purpose-specific consent and unsubscribe checked at send time; tenant-scoped audit, quotas and idempotency required. POST_MVP remains; no external send authorization or new baseline BSR.


## Owner decision 2026-12-09 — PARKED

Excluded from active product development and active maturity denominator by [CR-MVP-FINANCE-FOCUS-01](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md). This document is historical, not an implementation instruction. No reactivation without explicit owner decision. Existing migration history and shared security/consent obligations remain unchanged.

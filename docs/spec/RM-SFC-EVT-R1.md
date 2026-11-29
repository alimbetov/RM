# RM-SFC-EVT-R1 — EVT — Event Builder

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Только утверждённый EVT-01 и durable in-app/mock delivery.

## 2. Нормативы и исходные данные
- [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md)
- [RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md](RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сверить typed rules, preview, owner/tenant, idempotency; внешние рассылки не активировать.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## 5. Universal Event Builder — functional target
[RM-EVT-UNIVERSAL-R1.0 / R1.0A](RM-EVT-UNIVERSAL-R1.0.md) records the owner-requested low-code target and FC-01–18 service traceability. Design only; no MVP scope, BSR count, admission or production change. Next implementation remains IE-06 R1.2B subject to operative DAG and existing gates.

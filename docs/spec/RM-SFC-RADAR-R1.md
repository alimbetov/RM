# RM-SFC-RADAR-R1 — Radar — контроль сроков

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
R0.1 в утверждённом scope; R0.2+ и F2H отложены.

## 2. Нормативы и исходные данные
- [RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md](RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md)
- [RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md](RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сохранить действующие контракты timing, security и performance; не активировать R0.2+ без CR.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## 5. Inventory Radar — planned integration
[RM-RADAR-EVT-INVENTORY-R1](RM-RADAR-EVT-INVENTORY-R1.md) specifies I01–I04, owner-backed signals, NIGHT reconciliation and EVT Inbox. Design only; current Radar R0.1 scope and all resumption gates unchanged.

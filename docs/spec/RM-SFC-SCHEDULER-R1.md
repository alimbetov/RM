# RM-SFC-SCHEDULER-R1 — Scheduler — вычислительный контур

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
NIGHT/INTRADAY scheduling и статистическая целостность.

## 2. Нормативы и исходные данные
- [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md](RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md)
- [RM-SFC-ANALYTICS-FX-EVT-CROSSWALK-v1.json](RM-SFC-ANALYTICS-FX-EVT-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сохранить обязательные P1–P8, lease/fencing/multi-pod, transactional integrity, performance и actual evidence.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

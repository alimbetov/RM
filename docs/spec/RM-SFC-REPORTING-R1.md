# RM-SFC-REPORTING-R1 — Reporting — отчётность

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Report generation, catalog, publication и существующие lifecycle contracts.

## 2. Нормативы и исходные данные
- [RM-REPORTING-FC-R1.0.md](RM-REPORTING-FC-R1.0.md)
- [RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md](RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сохранить P4.1A.5-Q → P4.2 только после GREEN; C02/C06 OPEN. Не создавать альтернативу Reporting FC.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## История перенесённых работ

Исторические записи перенесены дословно из [исходного ТЗ на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Статусы относятся к указанному в каждой записи моменту; актуальный статус находится в начале этого файла.

## Reporting lifecycle alignment (2026-11-28)
See [RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md](RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md). Preserve P4.1A.5-Q → P4.2; P4.1B is a planning alias only. RP-J design IDs require existing scenario mapping, no registry denominator or qualification changes.

## Reporting FC-R1.0A (2026-11-28)
[Report inventory and source audit](RM-REPORTING-FC-R1.0.md), [registry](RM-REPORTING-FC-REGISTER-v1.json): all 383 index records and 85 atoms screened, with commerce and FX/Scheduler/EVT crosswalk candidates; 12 design templates, 9 bounded bindings, 3 gated diagnostic files, 12 operational candidates. No new denominator, approval, N/A or PASS. P4.1A.5-Q → P4.2 after GREEN; C02/C06 OPEN; controllers STOP until service freeze. Next FC-R1.0B semantic scope/artifact adjudication.

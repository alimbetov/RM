# RM-SFC-INTELLIGENCE-R1 — Intelligence — аналитическое ядро

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Отдельный scope; знаменатель базовых BSR не применяется. Текущий допуск определяется существующим нормативом, новая квалификация не заявлена.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
Утверждённый bounded Intelligence, Customer/Warehouse 360, ABC/XYZ, canonical facts.

## 2. Нормативы и исходные данные
- [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](RM-INTELLIGENT-COMMERCE-MASTER-R1.md)
- [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md](RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md)
- [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Следовать MIC и IE DAG, независимые distinct/currency/period/coverage oracles; не расширять MVP.

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## История перенесённых работ

Исторические записи перенесены дословно из [исходного ТЗ на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Статусы относятся к указанному в каждой записи моменту; актуальный статус находится в начале этого файла.

## SFC-R1.0B.2B.4 — FX / Intelligence / EVT / Scheduler semantic and mathematical crosswalk
[Crosswalk](RM-SFC-ANALYTICS-FX-EVT-CROSSWALK-v1.json), reviewed 9fa5bd9b34ac4b2900527b0fc48fbdf7c3c6cd8d: {"fxRequirements":24,"fxVariants":80,"fxSourceLinks":108,"schedulerPackages":8,"sectionObligations":26,"findings":8}. FX 24 requirements and 80 proposed cases preserve declared trace links; scheduler P1–P8 existing acceptance not modified; selected sections of MIC-R2/B4/B5/EVT/Reporting extracted. No new qualification, runtime, scope or CI change. Reporting P4.1A.5-Q → P4.2 after GREEN; F2H deferred. Next B.2B.5 remaining domains and canonical closure; full semantic document coverage still open.

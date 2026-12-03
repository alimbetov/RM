# RM-SFC-CROSS-DOMAIN-R1 — Cross-domain — междоменные сценарии

**Ветка:** base_dev. **Миграция ТЗ:** 2026-11-28, исходный SHA `78c60ff7273593af343a42b02efadc8dc9a821f0`. **Статус:** Предметный SFC-аудит не начат. Наличие исходных методов/старых тестов не означает отсутствия реализации или квалификации.

[Общий стандарт и навигация](RM-SFC-INDEX.md) · [Канонический индекс](RM-SFC-CANONICAL-INDEX-v1.json) · [Матрица сервисов](RM-SERVICE-CAPABILITY-MATRIX-v1.json) · [Реестр пробелов](RM-FUNCTIONAL-GAP-REGISTER-v1.json)

## 1. Границы функционала
BUS/QR journeys, A/B/AB, migration и Exact-SHA evidence.

## 2. Нормативы и исходные данные
- [RM-SFC-COMMERCE-CROSSWALK-v1.json](RM-SFC-COMMERCE-CROSSWALK-v1.json)
- [BSR — сценарные контракты](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md)
- [BSR — трассировка методов и тестов](RM-BSR-R1-TRACEABILITY-R1.1.json)

## 3. Что необходимо проверить и доработать
Сверить сквозные owner boundaries; CORE-XD-04/05 без кандидатных JUnit привязок — это evidence gap, не автоматически дефект реализации.

### Обязательные базовые BSR (5)

Таблица переносит исторические candidate gaps из действующего BSR, а не утверждает текущие дефекты. Перед изменением кода сверять с актуальным SHA и последующими результатами ниже.

| ID | Сценарий (каноническое название) | Исторический открытый вопрос |
|---|---|---|
| CORE-XD-01 | Business journey integrates IAM CRM TASK catalog stock and order | BUS использует new VerifiedActor, обычную TASK и email-first checkout; CRM buyer link, cancellation и signed chain не доказаны одним journey. |
| CORE-XD-02 | Verified QR list price reaches immutable pickup and returned stock | Два маршрута существуют, decoder stub; tenant/email/warehouse setup через SQL/repos; нет WRITE_OFF полного J1. |
| CORE-XD-03 | A/B/AB actor tries foreign customer/offer/order/stock/QR/media using UUIDs and list filters | Старая привязка к negotiated happy path неверна; собрать A/B/AB по всем owner reads/list/count/history/bytes. |
| CORE-XD-04 | Populated old schema→Liquibase→restart→read and replay historical orders/link/receipt/stock | Старая привязка к oversell не относится к upgrade; использовать populated workflows, baseline schema/fixtures, restore и hash исторических rows. |
| CORE-XD-05 | Frozen candidate SHA → mandatory H2/PG/security/infra jobs and per-ID evidence → no unexpected skip | Старая привязка к seller suspend × checkout неверна; gate является workflow+verifier+artifact set, не одним JUnit методом. |

Точные исходные контракты, owner groups, Java anchors, таблицы и candidate tests находятся в BSR traceability (не дублировать его как второй управляющий реестр).

## 4. Формат накопления работ

Для каждого инкремента: реализованный функционал; конкретные отсутствующие операции; подтверждённый дефект (класс/метод/SQL/причина); исправление и SHA; фактические тесты/результаты/артефакты; оставшиеся задачи. Отделять исторические candidate gaps, исправления и подтверждённое исполнение. Общие правила в [индексе](RM-SFC-INDEX.md), полный audit protocol в [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md).

## История перенесённых работ

Исторические записи перенесены дословно из [исходного ТЗ на фиксированном SHA](https://github.com/alimbetov/RM/blob/78c60ff7273593af343a42b02efadc8dc9a821f0/docs/spec/RM-SFC-R1.md). Статусы относятся к указанному в каждой записи моменту; актуальный статус находится в начале этого файла.

## SFC-R1.0B.2B.3 — commercial semantic crosswalk
[Commerce crosswalk](RM-SFC-COMMERCE-CROSSWALK-v1.json), reviewed f784f6f59a2b9adbc62b2fc33e8322d6a1f0b3e1: {"qrRules":50,"coreScenarios":37,"r3":26,"dual":12,"sectionObligations":9,"findings":6,"variantFamilies":8}. Preserve draft status, explicit owner scope, physical versus financial effects, one order engine and canonical fact identity. Candidate links not equivalence; no new PASS. Reporting P4.1A.5-Q → P4.2 after GREEN, F2H deferred. Next B.2B.4 FX/Intelligence/EVT/Scheduler. No runtime or CI change.


## XD-R1 — пользовательский процесс как первичный слой

[RM-XD-R1 User Process First & Cross-Domain Qualification](RM-XD-R1-USER-PROCESS-FIRST-CROSS-DOMAIN-QUALIFICATION.md) — owner-requested audit specification: 30 локальных UP-семейств, user journey → existing scenario/variant → provider/consumer contract → owner data/transaction → independent oracle → exact-SHA evidence. Это расширение методики аудита, не новый registry, BSR denominator, runtime или release gate. UP-карта candidate; R1.0A/B NOT_RUN. Existing scope/DAG and Production HOLD unchanged.

## Owner direction 2026-12-03 — One RM / integrated functional closure

RM is one productive modular business platform, not isolated CRUD modules. A module's independent closure is necessary but not sufficient for integrated backend closure. Use existing XD-R1 user-process-first contracts, 59 baseline BSR and approved extensions; no second workflow engine, release gate or scope denominator.

| Functional group | Owner modules / capabilities | Integration result |
|---|---|---|
| Foundation | IAM, KMS, Organization | trusted actor, tenant, key and location lifecycle |
| Customer work | CRM, Tasks, Files & Media Library | authorized customer, responsibility, task and media lifecycle |
| Offer | Catalog, Storefront, FX | consistent SKU, currency, price and publication |
| Commerce | Inventory, Sales, QR Commerce, Picking & Handover, Returns | one commercial/physical lifecycle and reconciled stock |
| Intelligent management | Intelligence, Scheduler, Radar, Reporting | committed facts, calculations, signals and authorized reports |
| Automation | Event Builder, Notification & Email Delivery | typed event, condition, audience, action, durable in-app/mock effect |

All 20 named functional directions are visible: 19 canonical owner modules and separately assessed EVT delivery capability. GEO, Audit, Finance, Cross-domain, Marketing and Subscription remain explicit canonical modules; COMMON remains shared kernel. Scope and evidence independent. Marketing and external email are future gated targets, not authorization to send.

Every provider-consumer edge must identify the business operation, owner method, input/output DTO and semantic version, tenant and object authorization, source of truth, transaction boundary, idempotency and concurrency rule, errors and forbidden effects, actual test and exact-SHA result. Use atomic same-DB owner commands where required; use committed canonical facts and durable receipts for approved asynchronous actions. No bypass of owner state, permissions, consent or KMS boundary. No duplicate order, stock, identity, event or delivery engine. No arbitrary rule execution.

Reconcile existing BUS, QR, employee responsibility recovery, analytical/report and approved EVT in-app/mock journeys using the actual service and HTTP contracts, positive/negative/concurrent/recovery evidence. Historical facts and rollback/replay must not create unintended sends or stock effects. Each module retains its own closure assessment; cross-domain acceptance verifies the complete user outcome with an independent oracle. No PASS inferred from source presence. Use existing gates; PERF frozen except defects/mandatory SLA; production HOLD.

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


## Owner decision 2026-12-03 — first-class Event Builder
EVT (BPC-23) is a first-class business automation module with independent RM-EVT-FINAL assessment, not a Reporting or Intelligence submodule. All 25 existing canonical modules plus COMMON remain in the closure inventory, including Finance, GEO, Audit, Cross-domain, Marketing and Subscription. Each receives a separate scope/contract/implementation/evidence/admission assessment; post-MVP entries remain visible without automatic implementation authority. Notification & Email Delivery is a separately assessed EVT capability shared through explicit owner ports, not a duplicate domain registry entry. Marketing owns campaigns, CRM owns contact/consent, IAM owns identity messages. Advertising, external email and broader automation are product roadmap targets, not authorization to send now. Existing EVT-01 in-app/mock scope, 59 base BSR, historical evidence and release gates unchanged. PERF expansion remains frozen.

### RM-EVT-FINAL independent work queue
F1 event catalog; F2 typed conditions; F3 rule lifecycle/revisions; F4 audience; F5 templates; F6 action registry; F7 Scheduler integration; F8 Intelligence/Radar; F9 Reporting; F10 notification/email delivery; F11 durable execution/retry; F12 audit; F13 REST/DTO/OpenAPI; FQ independent qualification. Review existing FC-01–18 and tests before implementation. For marketing delivery require purpose-specific consent, send-time suppression/unsubscribe, tenant fences, quotas, deduplication, safe rendering, audit and provider outcome reconciliation. External delivery and campaign execution HOLD until separate scope and admission; no real recipient sends during qualification.

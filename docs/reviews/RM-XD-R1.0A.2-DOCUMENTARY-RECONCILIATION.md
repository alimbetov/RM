# RM-XD-R1.0A.2 — User Process Semantic Depth & Documentary Reconciliation

**Branch:** base_dev · **Reviewed SHA:** `a15989cdf0d85eb79b662c0d4ff658b79893fe89` · **Date:** 2026-11-29.  
**Status:** 118/118 SOURCE DOCUMENTS FETCHED & INDEXED / 30 PROCESS CARDS DRAFTED / SEMANTIC ADJUDICATION PARTIAL / NOT_RUN / PRODUCTION HOLD.

## 1. Результат и честная граница

В продолжение [R1.0A](RM-XD-R1.0A-PRIMARY-USER-PROCESS-INVENTORY.md) прочитаны через GitHub все 118 документов из master.documentReviewQueue на одном SHA; ошибок чтения нет. Индексы содержат path, blob SHA, число строк, кандидатные UP links, ограниченные извлечения заголовков/нормативных anchors с номерами строк. Это машинная выборка, НЕ полное ручное извлечение всех atomic requirements, не проверка всех JSON rows и не доказательство semantic closure. Для JSON и длинных документов ограниченные excerpts не заменяют оригинал. Не утверждать 118/118 semantic APPROVED.

Подготовлены [30 предметных process cards](RM-XD-R1.0A.2-USER-PROCESS-CARDS.md), 180 локальных шагов, для каждого роли, scope, состояния, альтернативы, observable feedback, candidate edges и исходные документы. Шаги — audit decomposition, не новые canonical scenarios или authorization. Сохранены 383 master keys, 59 базовых BSR, текущие registry schemas и release gates. Сопоставление отдельных variant-level atomic requirements, обратная трассировка и исполнение тестов остаются открыты. Никакого нового PASS.

### Индексы исходных документов (D001…D118)

- [document-index-01-15.json](xd-r1.0a2/document-index-01-15.json)
- [document-index-106-118.json](xd-r1.0a2/document-index-106-118.json)
- [document-index-16-30.json](xd-r1.0a2/document-index-16-30.json)
- [document-index-31-45.json](xd-r1.0a2/document-index-31-45.json)
- [document-index-46-60.json](xd-r1.0a2/document-index-46-60.json)
- [document-index-61-75.json](xd-r1.0a2/document-index-61-75.json)
- [document-index-76-90.json](xd-r1.0a2/document-index-76-90.json)
- [document-index-91-105.json](xd-r1.0a2/document-index-91-105.json)

Кандидатное распределение документов по UP не исчерпывающее, cross-cutting применяется по смыслу. Существующий master.documentReviewQueue не редактировать до фактической semantic adjudication. Дополнительно прочитаны выбранные актуальные I01, EVT universal/IE-06, Reporting integration и master contracts; они не увеличивают исходный знаменатель 118. Supplement ссылки на остальные SFC/FC контракты — для последующего source review.

## 2. Общие обязательства по каждому шагу

- Actor: реальные permissions/VerifiedActor/tenant/object/warehouse scope, не persona=role; A/B/AB, revoke и disabled feature.
- Начало/конец: observable read и explicit outcome, including error/conflict/retry. Не считать команду завершённой без соответствующего owner state/receipt.
- Для каждой мутации: exact legal transitions, transaction/lock order, immutable history, expectedVersion/idempotency, concurrent winner and zero forbidden effects.
- Для async: owner commit, stable identity, consumer receipt/retry/replay, pending/stale visibility and recovery; не ожидать exactly-once transport.
- Для read: get/list/count/search/filter/pagination/history, current authorization, no PII leakage; explicit quality and period/units; no fake zero.
- UAT с внешним OIDC/HTTP/browser/device отдельно G2/G3, service-first G1. Сохранить actual SHA/run/job/attempt and independent SQL oracle.

## 3. Нормативные расхождения и решения к сверке

Ниже содержательная сверка выбранных ключевых anchors (не новые owner decisions). Если противоречие не разрешено действующими normative sources, оставить DECISION_REQUIRED. Исторические статусы относятся к указанным source SHA.

| ID | UP | Источники и различие | Правило аудита / статус |
|---|---|---|---|
| SD-01 | All | D115 Product Targets R1 vs D114 Product Strategy R2 и D113 Freeze | R1 expressly superseded for active targets; Business + QR Commerce. Historical RM Network не расширяет scope. |
| SD-02 | UP-22 | D104 TASK R2 originally cancellation decision vs D100 R3 | R3 explicit CANCELLED and QUEUED, manager explicit reconcile; no auto-cancel. Earlier omission is not present gap without code review. |
| SD-03 | UP-08/19/22 | D100/102/103 CRM cancellation and SLA/outbox vs automatic notification expectations | T00/manual reconciliation separate from future obligation/delivery; no implicit auto activation. |
| SD-04 | UP-01/03/04 | D47 approved seven modes vs draft entity model, D46 email proof vs OIDC | Personas not new IAM roles; confirmation does not login; nonregistered invite/offboarding require scope and actual owner audit. |
| SD-05 | UP-09/28 | D41 synthetic confidential-data gate, D42 older unencrypted binary decision, reporting publication encrypted storage contract | Do not generalize storage policy across generations/owners; resolve actual admitted encryption/classification and file contract; no confidential production claim. |
| SD-06 | UP-12 | D35 PARKED heading vs later FX development and existing scoped exceptions | Inspect explicit CR/approval and actual route. Code presence neither permits SYSTEM_AUTO nor means absent; no new activation. |
| SD-07 | UP-16/17 | D74 48h/3 counter UAT candidates vs D81 broad canonical draft | Verify approved commercial values; not production defaults. Stable ref is not bearer auth. |
| SD-08 | UP-18/19/20 | D12 execution channel, D75/D81 READY, D77 return | READY/proof-required no generic fulfill; no-show/reschedule decision; return is not cancel or historical status rewrite; no fake finance. |
| SD-09 | UP-13/14/24/29 | D54 quantity R1 historical qualified vs D55 valuation and D63 warehouse analytics | Quantity qualification not COGS/FIFO/working capital; ABC basis and UOM require owner evidence. |
| SD-10 | UP-23/25 | D49/50 older INSIGHT, D3/4 and D5–11 B4/B5 vs old BSR-INS | Use current bounded INT contracts and exact evidence. Observation ≠ causal proof; DecisionEligibility blocked. |
| SD-11 | UP-23…28 | D51/52 operative DAG R1.2 vs historical stabilization pause in D53/63 | Operative amendment governs stage order; not blanket feature expansion or production permission. |
| SD-12 | UP-22/26 | D56 R0.1 authorized read-only vs D57 R0.2 and D86 broad Radar vision | R0.1 scoped; R0.2 and expanded signals separate gates; no automatic reminder implied. |
| SD-13 | UP-26/27 | D40 transport, I01/IE-06/Universal EVT | Inventory owns signal state; independent consumers. I01 polling-first with qualified UOM; source reservation change may lack STOCK_MOVEMENT; draft/preview != active delivery. |
| SD-14 | UP-28 | Reporting integration and P4.2 vs dataset READY/file AVAILABLE | No REPORT_PUBLISHED before authoritative commit; logical publication identity != format file; revoke blocks replay visibility. |
| SD-15 | UP-20/21/29 | D77 physical return, SFC Finance, CRM payment scenarios | Core negative financial invariants separate from full post-MVP ledger/payment; no fake refund/revenue. |
| SD-16 | UP-30 | D47 modes/tariff category vs D113 and SFC Marketing/Subscription | Mode approval not authorization for complete payment/campaign lifecycle; explicit CR required. |
| SD-17 | All | D18/19 CI advisory impact and D110/111 exact proof | No inherited PASS, skipped test or selective advisory result as release evidence. Actual exact-SHA gates remain. |

## 4. Пробелы пользовательского результата и следующие точки

| Priority (audit, not implementation) | Families | Required reconciliation |
|---|---|---|
| P0 | UP-03/04/05 | Invite decline/expiry/revoke, LEFT/rejoin, staff detail, ownership and handover; verify state and downstream grants; decide scope. |
| P0 | UP-15…20 | Receipt/status/history across actor handoff; prove reserve/debit/return atomically, stale price and repeated proof, no fake financial effect. |
| P0 | UP-23/26/27/28 | READY vs PARTIAL, stable signal episode, fresh audience, recovery, ACTIVE gap and report publication; evidence/consumer binding first. |
| P1 | UP-06…14/21/22 | Search/list/get, history, owner constraints, manual reconciliation/feedback and actual scope. |
| P1 | UP-24/25/29 | Independent metric/lineage, complete 360 card, abstention, audit/reconciliation explanation. |
| Scope-only | UP-30, full finance/automatic action | Remain post-MVP or explicit CR, not missing mandatory capability. |

Не объявлено новых подтверждённых runtime defects или orphan services: это предметный documentary audit, не source graph. 9 alias groups предыдущего R1.0A сохраняются; overlap не означает equivalence.

## 5. R1.0B entry and semantic remainder

Перед code changes нужен read-only actual graph для каждого локального step (включая deferred/decision edges), source path/method, owner table/FK/lock, transaction, permission, feature flag, event/consumer/receipt, tests. Одновременно закрыть atomic documentary obligations: пройти все applicable source sections/JSON rows, preserve original namespace:ID:variant, link each requirement to UP-step or cross-cutting control with reviewer reason, identify unassigned/new documentary obligations without mutating canonical denominator. Reconcile historical statuses and alias groups, decisions separately. Semantic review not closed merely by 118 fetched or 180 steps. R1.0B may begin as source inventory but no functional closure or implementation authorization until applicable semantic questions resolved. No Java/SQL/CI/registry edits, no new gates, no tests executed. Production HOLD.

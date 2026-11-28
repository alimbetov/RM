# RM-RADAR-EVT-INVENTORY-R1 — Inventory State Monitoring & Business Automation

**Ветка:** base_dev. **Версия:** R1.0. **Дата:** 2026-11-28.
**Статус:** DESIGN BASELINE / NOT IMPLEMENTED / NOT QUALIFIED / PRODUCTION HOLD.
Исходный baseline дизайна: c9a3cb0b8d2d09037319438e0b9ce5205fc87b81; подготовленный EVT/CI candidate: c8f7c7e51450f132929b4d77d9443786d6b7f3fc.

## 1. Цель и границы

Автоматически выявлять четыре складские проблемы каждого tenant, отображать их в Radar и уведомлять допущенных пользователей через Event Builder. Минимум новых компонентов, PostgreSQL-first, service-first. Не дублировать IAM, Scheduler, транспорт, Condition Engine, Template Engine, Inbox или аналитический движок.

Документ является предметным проектным контрактом, не CR, не runtime admission. Действующие MVP Freeze, DAG, Analytics First, R0.1D и performance gates сохраняются; implementation only after applicable scope admission and EVT PostgreSQL qualification. Локальные FR/Q/пакеты не меняют BSR denominator и обязательные release gates. Никаких автоматических закупок, освобождения резервов, stock correction, FX repricing, внешних отправок, Kafka/Redis, ML или production activation.

Нормативы:
- [Radar Vision](RM-RADAR-VISION-R1-INTELLIGENT-BUSINESS-CONTROL-CENTER.md), [Radar SFC](RM-SFC-RADAR-R1.md)
- [Inventory SFC](RM-SFC-INVENTORY-R1.md), [Inventory functional completion](RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md), [Valuation](RM-INVENTORY-VALUATION-R1.md)
- [Universal EVT](RM-EVT-UNIVERSAL-R1.0.md), [IE-06](RM-EVT-IE06-MULTI-DOMAIN-ADMISSION-R1.md)
- [Intelligence SFC](RM-SFC-INTELLIGENCE-R1.md), [Scheduler SFC](RM-SFC-SCHEDULER-R1.md)
- [Transport](RM-EVENT-TRANSPORT-POSTGRES-OUTBOX-REDIS-READINESS-R1.md), [DAG](RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md), [MVP scope](RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md), [Platform Standard](../architecture/RM-PLATFORM-STANDARD-R2.md).

## 2. Ownership and execution

INVENTORY owns operational facts, available stock, reservations, stocktake; INTELLIGENCE owns qualified metrics, periods and lineage; SCHEDULER owns occurrences/deadlines; a minimal INVENTORY-owned signal evaluator/state service owns signal transitions (use existing owner components if sufficient). Radar remains read-only consumer, EVT owns rules, audience and delivery. Neither consumer must be a dependency of owner business commands. No direct cross-domain writes.

Flow: committed owner source or qualified analytical result → scoped evaluation → atomic signal state/transition + existing durable event transport → independent Radar read and EVT consumption → existing Inbox. No business lock is held during remote I/O; no synchronous notification in stock posting. First use static audience and in-app only, separately admitted. Dynamic audience, TASK actions and reminders remain later EVT scope.

## 3. Functional requirements and source anchors

All thresholds below are illustrative, not tenant defaults. Confirm owner methods, DDL, permissions and evidence at implementation SHA. Java anchors under src/main/java/kz/rm; names of proposed classes/events/tables are not assertions of existence.

| FR / Radar ID | Source and trigger | Deterministic condition | Recovery |
|---|---|---|---|
| FR-01 / I01 LOW_AVAILABLE_STOCK | inventory.StockBalanceQueryService, InventoryReservationService, crm.inv_stock_balance; committed stock or reservation change; NIGHT reconcile | Authoritative available quantity (on_hand - reserved where owner semantics permit; respect eligibility/quarantine/UOM), critical <= C; warning <= W; C < W < R | Previously problematic signal recovers at >= R; explicit severity and hysteresis rule |
| FR-02 / I02 LONG_LIVED_RESERVATION | InventoryReservationService, crm.inv_reservation_event; due occurrence / bounded age check; NIGHT reconcile | ACTIVE only; age = evaluatedAt - authoritative reservation activation instant; critical >= criticalAge; warning >= warningAge; active state rechecked at evaluation | RELEASED / FULFILLED, or owner-confirmed terminal state |
| FR-03 / I03 STOCKTAKE_DISCREPANCY | InventoryStocktakeService, committed POSTED stocktake line; NIGHT reconcile | delta = counted_on_hand - book_on_hand; abs(delta)/book_on_hand*100 when book > 0; otherwise configured absolute threshold in compatible UOM | Explicit authorized review/disposition; posting adjustment or reading current balance is not recovery |
| FR-04 / I04 EXCESS_OR_SLOW_STOCK | Intelligence / Warehouse 360; successfully committed, admitted NIGHT metric evidence | average_daily_sales = qualified fulfilled sales quantity / closed civil days; physical stock as of same cutoff / average_daily_sales; OR days since last qualified sale; first release WARNING only | Qualified observation below configured limits with explicit recovery semantics |

I01 examples W=100, C=30, R=110 units; on_hand=150, reserved=125 gives available=25 CRITICAL. NORMAL enters WARNING at <=W; prior WARNING/CRITICAL remains problematic between W and R, CRITICAL may de-escalate to WARNING above C. At >=R return NORMAL. If owner availability differs from simplified subtraction, the qualified owner result prevails. Reservation change can reduce availability without physical STOCK_MOVEMENT; do not infer reservation from stock movements. Transfers check both relevant warehouse scopes after commit. Initial zero/absence is UNKNOWN unless owner proves an initialized complete zero.

I02 examples 24/48 hours; use actual elapsed duration, not civil date differences; no order-created timestamp or last-update proxy. Future timestamp, missing activation or ambiguous history → UNKNOWN. No automatic release. Initially use bounded scheduled polling if no admitted per-reservation deadline contract exists; reuse existing Scheduler only after appropriate admission, not a second timer per reservation.

I03 examples 500 book, 465 counted, delta=-35, abs deviation=7%; illustrative warning 2%, critical 5%. Compare absolute percent with >= thresholds, critical first; require nonzero absolute thresholds for book=0; negative or incompatible evidence → UNKNOWN. No synthetic 0%; a zero delta is NORMAL. Preserve signed delta and immutable before-adjustment evidence. Identity per stocktake+line/SKU as owner uniqueness supports. Historical incident remains visible until authorized disposition; until such workflow exists, no automatic recovery or mutation.

I04 examples coverage >90 days or no-sale age >60 days, positive physical stock, closed lookback window (explicit tenant-approved length, e.g. 30 days). Use compatible SKU/warehouse/UOM and cutoff, qualified fulfilled sales only; exclude internal transfer, write-off, correction. Return treatment and warehouse attribution must be defined by metric owner; no invented net sales. Zero demand with complete history and positive stock: NO_SALES branch, coverage undefined, not zero or infinity persisted as numeric; require sufficient approved window/age evidence for warning. No stock and proven complete source: NORMAL for excess-stock branch. Missing history, UOM, stale result or non-comparable periods: UNKNOWN. Use approved methodology and existing derived metric engine if applicable. Monetary valuation, margin, ML and forecast out of scope until separately qualified.

## 4. Trigger and schedule contract

| Source | Evaluation |
|---|---|
| I01 stock/reservation committed change | Scoped SKU+warehouse evaluation, NIGHT reconciliation for missed events |
| I02 reservation deadline | Recheck active state when due; bounded sweep fallback; NIGHT reconcile |
| I03 stocktake POSTED | Evaluate immutable line evidence; NIGHT reconciliation |
| I04 NIGHT | Only after authoritative successful calculation/commit for matching tenant and closed period |

NIGHT means a qualified result, not clock time or job start. Use tenant IANA timezone, half-open periods, source version/asOf and actual quality. No global nightly scan per stock operation. Use bounded keyset batches, existing scheduler resource controls, retry and fair work allocation. If source producer missing, use explicitly admitted bounded reconciliation; no fake event or source ID. INTRADAY optional later after qualification. Deadline and night occurrence are distinct identities; replay must not produce duplicate business effects.

## 5. Tenant policy

Use existing suitable policy registry if verified; otherwise minimal versioned tenant-scoped policy storage. Policy includes stable policy ID, immutable revision, signal code, applicable warehouse/SKU or reservation/stocktake scope, effective interval, active status, qualified units, exact thresholds and where needed lookback. No ambiguous overlapping active policy per business scope; first release can restrict to explicit scope, no complex inheritance. I01 C>=0, C<W<R; I02 0<warningAge<criticalAge; I03 0<warningPercent<criticalPercent plus valid absolute thresholds; I04 positive coverage/no-sales thresholds and lookback. All arithmetic BigDecimal, durations/Instant, no binary floating point. No hidden defaults; NOT_CONFIGURED if absent. Policy edit requires authorized owner/admin, optimistic revision and audited change; no automatic historical alert blast. Explicit reevaluation on admitted active revision, preserving historical evidence and signal identity. Disabling policy is not recovery; suppress future evaluation/actions while retaining history.

## 6. Signal state and evidence

Business severity: NORMAL / WARNING / CRITICAL. Data quality separately READY / UNKNOWN / STALE / NOT_CONFIGURED. Unknown/stale must not downgrade or close previous confirmed problem; show last-known severity with quality and asOf. No business transition emitted on missing/stale data; quality shown in Radar. First valid observation establishes baseline; first observed problem creates one transition (previous unknown/absent explicitly represented, not fabricated NORMAL), first normal creates no alert. Recovery is transition to NORMAL, not persistent state. Same severity no new business transition; updates latest evidence/freshness if newer.

Stable identity: tenant + signalCode + stable policyId + typed subject (I01/I04 warehouse+SKU, I02 reservation with warehouse, I03 stocktake+line or owner-unique SKU with warehouse). Policy revision does not create a different incident. Store monotonic revision per signal transition; not wall-clock ordering alone. Reject obsolete observations via owner-defined source version/cutoff and policy revision; if not comparable, abstain and reconcile. Serialize updates using existing PostgreSQL locking order and bounded transaction. Historical fact I03 immutable; authorized review closure is a separate audited action, not automatic stock correction.

## 7. Minimal persistence and event contract

Prefer existing suitable storage; if absent, add only minimal tables with tenant composite PK/FK and unique constraints: versioned policy, current signal state and immutable transition/evidence history. No new notification table. Names below are provisional:
- inventory_signal_state: tenant, signal_id, code, typed subject keys, policy_id/revision, current severity, quality, latest evidence/source version, transition revision, evaluated_at.
- inventory_signal_transition: tenant, transition_id, signal_id, revision, previous/current severity, policy revision, immutable evidence (typed actual, threshold, UOM/period, reason, owner reference and method/version where applicable), occurred_at/recorded_at. UNIQUE(tenant,signal_id,revision); append-only. Avoid unvalidated polymorphic FK: owner type/scope-specific FK or checked owner binding.
- Policy revisions must remain available for referenced evidence; do not overwrite historical values.

Logical payload candidate INVENTORY_SIGNAL_CHANGED: tenantId, signalId, transitionId, signalCode, warehouseId, typed subjectRef, previousState (nullable only initial), currentState, revision, policyVersion, evaluatedAt, evidenceRef. Use existing canonical OwnerEventEnvelope/TransactionalEventPort semantics; reconcile actual CanonicalFactKey/registry with admitted producer; no second envelope/transport or fake canonical fact. Stable event identity tenant+owner+kind+transitionId; state transition and durable producer/outbox atomically commit. Immutable typed evidence must be resolvable after restart; no raw PII, secrets, capability or arbitrary URL. Event type name subject to source admission.

At-least-once, not universal exactly-once. One durable evaluation per admitted rule revision and event/recipient as applicable; existing discovery/evaluation/action receipts distinct. Event retries do not mutate owner sources. Reconcile source and transition; stale event cannot close or resurrect current problem. No polling full tenant per source event.

## 8. Radar and Event Builder

Radar: existing authorized list/detail provider, filters by warehouse/code/severity, current quality/asOf, actual value/threshold/UOM, link to authorized owner detail and history. Display active problems even if no EVT rule configured. Counters and details use same authorized scope. Radar read-only in this vertical; no implicit acknowledge mutation. I03 reviewed disposition requires separately admitted owner command.

EVT: extend existing typed EventFieldCatalog and safe template compiler after source admission. Common fields signal.code, signal.previous_state, signal.current_state, signal.warehouse_id, typed subject reference, signal.detected_at. Signal-specific fields only after semantic qualification: actual/threshold with unit and metric code, age_hours for I02, signed delta and deviation for I03, coverage and days without sales for I04. No generic untyped decimal comparison across metrics or UOM; forbid unsupported fields at compile time and UNKNOWN for missing values. Reuse closed typed conditions, immutable rules, static recipient list and existing safe localization/template. No arbitrary SQL/SpEL.

Example rule (logical, not parser syntax): WHEN INVENTORY_SIGNAL_CHANGED IF code=I01 AND current_state=CRITICAL WHO explicitly authorized users THEN IN_APP_NOTIFICATION. Recovery optional separate rule: previous in WARNING/CRITICAL and current=NORMAL. Rule activation, consumer and Inbox read must be separately qualified; no automated delivery before admitted. Recheck recipient tenant/domain/warehouse access at delivery and read; no broadcast from membership alone. An alert must not reveal hidden order/warehouse/item data. Render only admitted evidence fields. Prefer current-state recheck before stale operational alert delivery; historical I03 remains factual and must not be incorrectly suppressed merely by stock adjustment.

Example localized notifications (illustrative):
- I01: Доступно 25 шт. при минимуме 100 шт. Проверьте необходимость пополнения.
- I02: Резерв активен 52 часа. Проверьте актуальность заказа.
- I03: Выявлена недостача 35 шт. (7%). Рассмотрите результат инвентаризации.
- I04: Обеспеченность 140 дней при пороге 90. Проверьте будущие закупки.
- Recovery: Доступный остаток вернулся к допустимому уровню.

Delivery dedup identity tenant + transition + rule + immutable revision + recipient + action slot (use existing receipts, no new delivery framework). Same observation, NIGHT repeat, replay and worker restart must not produce duplicate message. Reminders, dynamic audiences, TASK and external channels deferred.

## 9. Security, recovery and performance

Use existing IAM VerifiedActor, explicit permissions and WarehouseStaffScopeService; confirm exact permission mapping in implementation. No implicit grant/fallback or service impersonation. Internal worker scoped and default off. Tenant composite FK and restricted role/RLS qualification where applicable; verify source, subject, policy, event, revision and recipient tenant consistency. Preserve account/workspace/warehouse lock order; no remote I/O under owner locks. Two tenants and revocation before/after admission mandatory.

Atomic transition/outbox with rollback; at-least-once consumer with existing durable receipt/intent and bounded retry, lease fencing, terminal failure evidence. Recovery after commit/relay crash without duplicate effect. Owner command succeeds independently of disabled/down EVT; Radar reads committed signal state independently. No uncontrolled full scans, unbounded payload, extra thread pool or index without evidence. Retain existing Radar 200ms/10% and applicable Scheduler/owner performance gates without relaxation, measure matched baseline and mixed workload. Clean + populated PostgreSQL and exact SHA evidence; no test skip as substitute for PASS.

## 10. Acceptance (local IDs; all NOT_RUN)

| ID | Scenario | Expected |
|---|---|---|
| Q01 | I01 cross warning threshold | WARNING once |
| Q02 | I01 critical threshold / equality | CRITICAL, no rounding error |
| Q03 | Reservation change without physical movement; release | Availability updates correctly |
| Q04 | I01 recovery threshold / oscillation | No flapping; one recovery |
| Q05 | Repeated NIGHT, same state | No duplicate transition/alert |
| Q06 | I02 active, age threshold/equality | Correct severity from activation |
| Q07 | Released before due / terminal race | No stale active-reservation alert |
| Q08 | I03 posted positive/negative discrepancy | Signed delta and absolute percentage correct |
| Q09 | Replayed stocktake / adjustment after post | No duplicate or false recovery |
| Q10 | Zero book, zero delta, missing count | Absolute comparison / NORMAL / UNKNOWN as appropriate |
| Q11 | I04 positive demand / high coverage | Qualified warning using aligned cutoff |
| Q12 | No sales with complete history vs missing/stale | NO_SALES branch vs UNKNOWN; no fake zero |
| Q13 | Incompatible UOM, metric or scope | Reject/UNKNOWN; no false signal |
| Q14 | Concurrent worker, same source | One transition/receipt |
| Q15 | Rollback after state change before commit | No state/event mismatch |
| Q16 | Crash after commit before relay; replay | Recover without duplicate Inbox |
| Q17 | Two tenants / foreign source/policy | Deny, no leakage |
| Q18 | Warehouse grant revoke both orders; inbox read | Fresh denial and correct fencing |
| Q19 | Late/out-of-order source observation | No rollback of current state |
| Q20 | Policy revision, absent/disabled policy | Controlled reevaluation; history preserved; no implicit recovery |
| Q21 | EVT disabled or unavailable | Owner and Radar continue independently |
| Q22 | Mixed real PG workload | Existing SLO, integrity and regression gates pass |

Add independent mathematical/source oracle, direct SQL constraint probes, clean+populated upgrade, tenant-safe counters/details, bounded batch/restart evidence. Record real test method, SHA and CI artifact for each scenario; no PASS by documentation. User acceptance: an authorized user observes a real I01 problem in Radar, receives exactly one matching Inbox message, and sees recovery after a qualified source change; same for later admitted slices.

## 11. Delivery plan

1. R1.0A — minimal signal policy/state + I01 owner evaluation, Radar provider, then existing admitted EVT Inbox end-to-end. Separate producer/consumer qualification; no automatic activation by design.
2. R1.0B — I02 + I03 using existing scheduler/owner evidence.
3. R1.0C — I04 and NIGHT Warehouse 360, after source metric/UOM/period qualification.
4. R1.0Q — integrated real PG, IAM, concurrency, replay, recovery, performance and regression.
5. R1.1 — user admission/API/UI under existing RM standards and separately approved scope.

Names of potential minimal components: InventorySignalEvaluator (pure calculation), InventorySignalService (state transition), InventorySignalRepository (persistence), SignalCode/SignalState enums; reuse current components wherever sufficient. No generic workflow framework or per-signal microservice. Do not prebuild FX/CRM extensions. One real I01 vertical first, only generalize shared logic justified by subsequent slices.

**Current blocker:** finish IE-06 R1.2C.2Q and applicable Radar/analytics scope admission before implementing this specification. Existing EVT candidate is not qualification evidence; no new runtime admission or change of production status.

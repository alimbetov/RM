# RM Reporting × Radar × EVT R1 — lifecycle integration
Date: 2026-11-28. Reviewed source: 7b2568211ddede723a7b12c6248451df060e4d55. Branch: base_dev.
Status: OWNER-REQUESTED DESIGN ALIGNMENT / DOC-ONLY / RUNTIME ADMISSION HOLD / PRODUCTION HOLD.

## 1. Scope and ordering
Preserve P4.1A.5-Q → P4.2 after actual GREEN. P4.1B is a planning alias for this integration package, not a replacement milestone or gate. Reporting publication may proceed independently within approved scope; Radar provider and EVT reporting triggers require explicit scoped admission, R0.1D and applicable EVT/IE gates. No new external sends, Redis, branch, permission, applied migration or CI policy change.
Normative: [SFC](RM-SFC-R1.md), [transport](RM-EVENT-TRANSPORT-POSTGRES-OUTBOX-REDIS-READINESS-R1.md), [Radar](RM-RADAR-VISION-R1-INTELLIGENT-BUSINESS-CONTROL-CENTER.md), [EVT scope](RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md), [DAG](RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md). Stricter gates prevail.

## 2. Owner and transaction contract
Reporting owns instance, dataset, file intent and publication state. Files owns encrypted storage and attachment. Catalog reads authoritative committed metadata with fresh authorization; it is not dependent on event projection. Radar is a read-only signal consumer; EVT owns recipient policy, intent and delivery. Scheduler owns occurrence/deadline. Intelligence owns qualified dataset/metrics. No parsing XLSX/PDF to derive metrics.
Existing ReportFilePublicationGate is an XLSX pre-publication guard, not publisher. Preserve verify outside caller transaction (bounded authenticated storage read), then admit in READ COMMITTED transaction, lock intended consumer, lockVerified, attach + state transition + canonical event/required durable intent atomically. Preserve existing lock ordering, 30-second evidence, actor/tenant/owner/digest/pointer validation; no remote I/O under business locks. Review actual DDL and consumer identity before coding; do not invent permission or lifecycle state. File object AVAILABLE is not report PUBLISHED. PostgreSQL/RustFS are not one distributed transaction: reconcile orphan intent/object, never delete referenced object, retry with stable identity and fencing. PDF is separate format admission, not reuse XLSX permit.
Use existing OwnerEventEnvelope and TransactionalEventPort semantics, not new event bus or IAM mail outbox. Per-consumer atomic receipt/effect, at-least-once, bounded lease/retry/replay; no global ordering or exactly-once claim. Source event identity tenant+owner+eventId; publication occurrence stable per admitted instance/version/format transition, exact key to be verified against schema. Distinguish logical report from each format artifact. One user-visible ready signal per admitted occurrence/policy; optional format availability update without duplicate ready notification.

## 3. Proposed typed event admission
| Candidate | Authoritative trigger | Scope |
|---|---|---|
| REPORT_PUBLISHED | committed authorized publication | first publication slice |
| REPORT_GENERATION_FAILED | durable terminal failure, not transient retry | later lifecycle admission |
| REPORT_QUALITY_REJECTED | durable owner quality decision | later lifecycle admission |
| REPORT_PUBLICATION_FAILED | durable terminal publication failure | later lifecycle admission |
| REPORT_OVERDUE | qualified Scheduler occurrence and deadline | scheduled slice |
| REPORT_SUPERSEDED / REPORT_REVOKED | committed owner transition | version/catalog slice |
| REPORT_DELIVERY_FAILED | EVT terminal delivery evidence | EVT slice |
Names are proposed; reconcile existing registry and schema first. Envelope has tenantId, sourceOwner, eventId, eventType, schemaVersion, subjectRef, occurredAt, recordedAt if distinct, actual sourceVersion if supplied. Minimal typed payload: instance ref, format, report code, approved period/asOf or evidence ref, safe status/reason code. No raw data, filenames containing PII, storage keys, JWT, recipient addresses, permanent URLs or evidence capability. Fresh authorization on signal read, notification delivery and catalog open; revoked recipients cannot infer report existence. No broadcast by tenant membership alone. Do not report scheduled/generated/delivered as published. A stale event cannot restore a revoked report; reconcile authoritative state. In-app only after admission; external MOCK only under existing EVT scope.

## 4. Scenario traceability
Local design IDs (not new accepted master-registry counts): RP-J01 manual report ready/open; RP-J02 terminal failure/quality rejection; RP-J03 duplicate/multi-pod/recovery; RP-J04 tenant and role revocation; RP-J05 scheduled occurrence/overdue; RP-J06 supersession/revoke and multiple formats. Map each to existing scenario ID+variant, actor, grants, owner, class/method, DDL, transaction, identity, receipt, independent oracle and actual SHA evidence before implementation. No fake zero or ready from incomplete dataset. Missing data remains unknown/blocked. Existing period/currency semantics unchanged.

## 5. Qualification and delivery
P4.1A.5-Q unchanged. After GREEN: P4.2 source/DDL/permission/EVT inventory and contract reconciliation → atomic XLSX publication and owner event → PG rollback/idempotency/race/crash qualification → catalog access → PDF admission → scheduled occurrence/delivery. Radar/EVT activation separately gated; reporting producer need not wait for unavailable consumers, but no false consumer PASS. Preserve existing Exact-SHA and performance gates (Radar 200ms / 10% where applicable); no new release gate.
RP-Q01 commit and exact one logical event; Q02 rollback no event; Q03 two tenants and foreign pointers; Q04 retry idempotency; Q05 2–4 pod races; Q06 storage-before-commit crash and orphan cleanup; Q07 commit-before-relay crash; Q08 duplicate/replay plus live; Q09 revocation both commit orders; Q10 bad ciphertext/hash/scan; Q11 expired evidence/pointer drift; Q12 unavailable consumer and independent receipts; Q13 stale/reordered event and supersession; Q14 multi-format notification identity; Q15 deadline/timezone/occurrence boundary and quality unknown vs zero; Q16 mixed PG load and existing Exact-SHA. Tests proposed, NOT_RUN. No new runtime admission or PASS by this document.


## 6. Functional coverage crosswalk
[Reporting FC-R1.0](RM-REPORTING-FC-R1.0.md) links RP-J01..06 to SFC obligations, not aliases or admission. RP-Q01..16 remain NOT_RUN. P4.1A.5-Q → P4.2 unchanged; no new gate/runtime.

## 7. Owner-requested user journey elaboration — RP-J01 / FRONT-VISION-01 (2026-12-04)

Status: DESIGN REFINED / TRACKED OPEN / RUNTIME ADMISSION HOLD. Reviewed HEAD 0221726e543985a5060b3b2006763bcf18d0fd76. Owner requests that a ready report be discoverable directly in Radar and opened/downloaded by the authorized user; do not lose this case. This elaborates existing RP-J01 and RP-Q01..16, not a new BSR ID, separate engine, approved expansion, or permission to bypass staged gates. See [FRONT-VISION-01](../strategy/FRONT-VISION-01.md), FV-010 Radar and FV-066/067 reporting center/history. Preserve P4.1A.5-Q → P4.2 after actual GREEN, separate Radar R0.1D/A1–A6 resumption and EVT source admission, service freeze and G2 transport/UI. Explicit scope authorization remains necessary for deferred Radar provider, report event triggers and exposed download API. Production HOLD.

### Source checkpoint and concrete gap
- Reporting FC-R1.0 records 12 XLSX design templates, nine bounded source bindings, three gated diagnostic forms, and historical 106/106 PG cases at d8567749 (global exact-SHA FAIL there). R02 internal dataset/upload/guard is not publisher. No general report catalog/download execution established. RM-R08/R09/R12 remain source gated; no fabricated actual values.
- ReportFilePublicationGate verifies trusted owner evidence and stored XLSX outside business locks, then fresh REPORT_GENERATE, FILES_ATTACH, FILES_READ and owner/pointer fences. It explicitly supplies no attachment/consumer transition/publication/download API. Do not reuse generate rights as an inferred universal read entitlement.
- Frozen Native route inventory at reviewed HEAD contains no report catalog/download or reporting Radar signal route. IAM ReportingHierarchyController is managerial hierarchy, not report delivery.
- Existing EventMaterializer, EventDispatcher and NotificationInboxService are infrastructure for eligible admitted events; their presence does not establish REPORT_PUBLISHED support. Current Radar approved scope R0.1 is TASK; R1+ provider expansion deferred. No report-ready runtime or AUDITED claimed.

### User-visible contract (design)
A qualified actor enters Radar in selected tenant. Report card displays safe report title/code, approved period or asOf, publication time, format, quality/coverage where admitted, and action "Open report"/"Download XLSX". Card refers to immutable published report instance and admitted format, not object storage key, private evidence, raw payload or permanent URL. Link resolves via Reporting owner authorization on every open and byte admission. Catalog is authoritative and remains available if event relay or Radar is unavailable; Radar is a bounded attention view, not the only discovery path or archive. Reopen after logout/login and navigate from report detail to scoped report catalog/history. No need to remember technical ID. UI does not show generated/STAGED/AVAILABLE as published; transient retry is not terminal failure. No unqualified report output, misleading paid/revenue metric, or unknown-as-zero. Superseded report handling follows owner retention policy; revoked report must not reopen or leak existence. No silent substitution of another version. Multiple formats may update same logical card only after separately admitted format publication; never duplicate the logical ready notification.

### Ownership and acceptance sequence
| Slice | Existing work reused | Exit criterion |
|---|---|---|
| P4.1A.5-Q | Existing Reporting file guard and populated storage qualification | Required exact-SHA GREEN; source and permission reconciliation |
| P4.2 | Reporting-owned instance/file-intent/attachment and canonical event | Atomic publish, exactly one logical occurrence, safe replay, rollback and storage orphan handling; independent PG oracle |
| Catalog/access | Reporting FC-R1.3 and existing Files authorization/storage | Scoped discovery/history, authorized immutable bytes, current permission checks, revoked/foreign/invalid pointer no disclosure; service-level first, transport separately admitted |
| Radar report provider | Existing Radar vision read-composition and A1–A6 | Bounded authoritative report-ready view, stable order/paging, tenant/recipient authorization before limit, no dependency on EVT delivery, current state revalidation; explicit resumption gate |
| EVT report trigger | Existing EVT typed source/recipient policy, receipt and in-app path | Admitted canonical event, per-consumer dedup, recipient lifecycle fencing, safe deep link and replay; no real external delivery |
| UI RP-J01 | FRONT-VISION-01 FV-010/FV-066/FV-067 | Authorized user discovers ready report, opens/downloads correct instance, reopens after new session, denied after revoke; no manual SQL or remembered ID |

No new endpoint names, DDL, permission names or specific state enum authorized here. Decide exact owner read permissions and storage byte admission by existing normative contract before coding. Fresh identity, active tenant membership, applicable warehouse and PII scope, recipient eligibility and current publication state must be enforced independently at signal/list/detail/download. Avoid remote storage I/O under business locks; use bounded verified bytes and final authorization/state/pointer fence before emission; no bytes admitted after revoke-first ordering, preserve documented admitted-read linearization if read-first. Fail closed and redact diagnostics; no cross-tenant existence inference via counts, cursors, timing, event payload or links.

### RP-J01 user acceptance variants (local trace to existing RP-Q; all NOT_RUN)
| Variant | Required proof | Reused qualification family |
|---|---|---|
| A happy path | Actual owner generation, publish, one event/card, correct exact file digest and authorized open | Q01,Q03,Q16 |
| B discovery/reopen | Fresh session, bounded list and detail, no remembered ID; catalog works while EVT unavailable | Q12,Q16 |
| C retries and concurrency | Duplicate request/event and multi-pod publication, one logical occurrence/card, distinct correct version | Q04,Q05,Q08,Q14 |
| D failure/recovery | Rollback no ready signal; storage/commit/relay crash, no orphan disclosure; restart recovers once | Q02,Q06,Q07,Q10,Q11,Q12 |
| E security | A/B/AB tenant, wrong warehouse, PII/role scope, suspended employee, revoked recipient, both revoke/read orders; independent no-byte/no-effect oracle | Q03,Q09,Q10,Q11 |
| F lifecycle | Stale event, supersede/revoke, multi-format update, old link does not revive | Q13,Q14 |
| G quality/time | Partial/missing data truth, approved report quality, schedule/timezone/deadline, no premature ready | Q15 |
| H load | Existing Radar p95 200ms / mixed degradation 10% where applicable; bounded report catalog/storage, mandatory exact-SHA | Q16 |

Track this as a residual user-process case under existing Reporting/Radar/EVT plans. Reuse evidence from P4, FC, EVT and Radar; map to approved scenarios and route IDs when admitted. Do not assign AUDITED or close RP-J01 until actual required service/PG and separately applicable HTTP/UI proof is accepted. Do not block independently qualified Reporting producer on unavailable consumer; do not claim end-to-end completion before all applicable slices. No runtime/gate changes in this elaboration.

## 8. Owner clarification — tenant-owned reports (2026-12-04)
Report publication belongs to the tenant, not the requester. For the admitted tenant-wide RM-R02 XLSX source, any active employee/owner in the selected tenant with current REPORT_READ, FILES_READ and SALES_ORDER_READ may discover, open and download its published reports, independent of requester identity, generation permission or EVT delivery. Requester remains immutable provenance and generation/receipt recovery remains actor-bound. A foreign tenant and its employees must not see metadata, counts, cursor-derived rows, event cards or bytes even with equivalent grants in their own tenant. Dual membership is evaluated independently in the selected tenant. No global owner bypass. Other templates with warehouse/PII/recipient-specific scopes must independently enforce those source permissions; do not generalize the R02 rule into blanket access. Radar must reuse the same authoritative access predicate; EVT eligibility must be evaluated per active recipient, with revocation fencing, not merely membership or generator identity. This is a scope clarification of RP-J01, not new product functionality. Runtime admission and existing gates remain HOLD.

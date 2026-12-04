# RM-RP-J01 technical FAS source review

Reviewed exact source 4e324c804a382bbff37ab97b565bee203c4c2efa; 2026-12-04. Owner-requested Reporting → EVT → Radar, R02 XLSX vertical slice. Review does not establish execution. Current push CI at review: 22 queued / 4 pending; exact admission 47340887186, domain PG 47340887007, intelligence targeted 47340887015, RustFS 47340886988. No current successful run admitted.

## Findings

| ID | Severity | Finding | Disposition |
|---|---|---|---|
| RP-FAS-001 | P0 | PublishedReportAccess.pointer assigned void admit result to UUID after tenant audience refactor | Confirmed static compilation defect; one-line repair saved in this increment; build pending |
| RP-FAS-002 | P0 | Native VerifiedActor transaction-bound, service requires own transactions and uses actor after REQUIRES_NEW; direct native adaptation cannot work | Open; reuse native session re-admission, no unverified UUID conversion |
| RP-FAS-003 | P0 | No report-ready Radar provider, REST catalog/detail/download, or admitted EVT consumer | Open user journey; no invented AUDITED routes |
| RP-FAS-004 | P0 | Publication owner event receipt exists, but ReportPublishedSource requires original generator capability and no EVT typed recipient source; no ACK policy | Open; same tenant authorization on every recipient/read, no dependency on delivery |
| RP-FAS-005 | P0 | Tenant access query filters by tenant and current REPORT_READ/FILES_READ/SALES_ORDER_READ; actor-bound generation retained; explicit same-tenant colleague/foreign role tests saved but not executed | Qualification pending; add dual membership, offboard, revoke during binary IO, both fence orders, missing/corrupt bytes |
| RP-FAS-006 | P0 | Deferred constraints bind attachment/consumer/receipt; new migration 0295/0296 and concurrency candidate unexecuted; independent JVM crash and populated upgrade absent | Open; DB negative controls, expiry, retry, commit-before-relay and retention proof |
| RP-FAS-007 | P1 | Catalog only R02 v1 XLSX; no period metadata, multi-row tie proof or explicit publication-order index | Open bounded catalog UX/performance review, no extra template admission |
| RP-FAS-008 | P0 | No runtime orchestration activation; existing P4.1A.5-Q exact admission and separate Radar/EVT gates not accepted | Open; no deployment or gate weakening |
| RP-FAS-009 | P0 | No current release proof for RP-Q01..16; historical component tests only | Open; accept named JUnit XML exact SHA/run/job/attempt/artifact digests, no automatic promotion |

Source review: publication commit writes attachment, consumer transition and immutable owner receipt within same transaction; stable instance consumer and replay. Catalog list/detail/download share tenant predicate, filters before limit, current IAM both phases, bounded verified bytes outside locks. Publication source and catalog classes remain dormant, no bean or transport admission. Historical 31 component tests at 896e0193 are not proof of new implementation. RP-J01 A–H not accepted. No controller routes for this process in native inventory. 0 AUDITED operations for RP-J01, denominator of intended transport not yet admitted. Module OPEN / NEEDS_REWORK / QUALIFICATION_PENDING. Production HOLD. No new schema, permission or checks changed in this review. Next: RP.2B.Q and native session fence design, then RP.3A–4A and RP.5, integrated proof. No local compilation/test execution.

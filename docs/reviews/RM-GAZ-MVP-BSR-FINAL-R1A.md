# RM-GAZ-MVP-BSR-FINAL-R1A — canonical reconciliation and actual evidence crosswalk

Evidence SHA `cc2ca7f75cd824f5395ada46c1049a7808ba727e` (base_dev, 26/26 observed push success). R11 technical closure preserved; no current production or business promotion. This is a historical evidence review, not a new admission gate or execution manifest.

## Reconciliation
64 traceability records = 59 REQUIRED_FOR_MVP + 2 REGRESSION_IF_PRESENT + 3 POST_MVP. The semantic design review contains exactly the same 59 IDs. The existing service report contains 54 core + 2 task addenda; normalize BUS-TASK-01/02 to BSR-TASK-01/02 only in this crosswalk. Keep the legacy 56-row service gate unchanged. Three omitted required scenarios are BSR-FILES-01, BSR-FX-01, BSR-FIN-01. No scope expansion.

Downloaded original exact-SHA manifest/PG/runtime/fixtures/Task archives. Verified 83 distinct previously mapped methods against canonical PG testcase XML (all one PASS, no skipped/failed match); 87 scenario-to-method bindings match source service map (FNV64 sanity 55ede38747e3b214; cryptographic provenance is manifest/source/PG hashes). Independently checked 40 supplemental method identities against the same XML, all one PASS. 32 of these are new distinct methods beyond old map; 115 total distinct mapped PG methods. All 57 service rows have actual mapped PostgreSQL evidence; 2 technical rows have actual workflow evidence. 59/59 actual evidence anchors, **0/59 full semantic acceptance**. Twenty browser markers are partial evidence only, not 20 distinct accepted BSR. Historical source gap statements retained for audit; reviewed residuals are narrower where body inspection supports them. No claim of fresh tests on this documentation successor.

## Group queue

| Increment | Required | Old GAP | Absent from service report | Actual evidence anchors | Accepted |
|---|---:|---:|---:|---:|---:|
| R1B | 8 | 1 | 0 | 8 | 0 |
| R1C | 8 | 1 | 0 | 8 | 0 |
| R1D | 6 | 0 | 0 | 6 | 0 |
| R1E | 12 | 2 | 0 | 12 | 0 |
| R1F | 17 | 1 | 0 | 17 | 0 |
| R1G | 3 | 0 | 3 | 3 | 0 |
| R1H | 5 | 3 | 0 | 5 | 0 |
| Total | 59 | 8 | 3 | 59 | 0 |

## Per-scenario residual acceptance
See [machine-readable crosswalk](RM-GAZ-MVP-BSR-FINAL-R1A.json) for exact source blobs, artifact IDs and digests, PG method/source paths, browser markers, routes and page candidates. Historical BSR gap not automatically cleared by a passing method. The following is a work queue, not an authoritative maturity register.

| BSR | PG bindings | Browser anchors | Residual |
|---|---:|---:|---|
| CORE-IAM-01 | 3 | 0 | Process restart / durable replay and explicit no implicit business grants after actual UI onboarding; independent per-variant review. |
| CORE-IAM-02 | 3 | 0 | Verify footprint implementation and every required variant against current native/OIDC boundary; durable per-variant review. Do not call whole BSR accepted from service test alone. |
| CORE-IAM-03 | 4 | 0 | One reviewed signed A/B/AB variant connecting invite, accept, grant, business command and independent owner deltas. |
| CORE-IAM-04 | 4 | 0 | Review both order schedules for every account/membership/permission variant and durable order/reservation/event oracle. |
| CORE-IAM-05 | 2 | 0 | Reconcile link read versus account revoke, retained immutable references, both commit orders and no new read. |
| CORE-IAM-06 | 3 | 3 | Strict signed QR setup, cross-warehouse A/B/AB and independent pick/receipt/movement evidence. |
| CORE-ORG-01 | 3 | 0 | Read full lifecycle/permission/history body, verify INACTIVE may preserve on-hand and CLOSED requires zero stock; actual UI location operations and per-variant acceptance. |
| CORE-ORG-02 | 6 | 0 | Review receipt bodies and close-vs-receipt/transfer/confirm applicable variants; signed entrypoint and normative no-stranding rule. Legal INACTIVE with preserved stock is not CLOSED. |
| CORE-CRM-01 | 1 | 0 | Нужны PERSON и COMPANY, same-name без merge, независимые encrypted/foreign-row oracles. |
| CORE-CRM-02 | 4 | 0 | Customer PERSON/COMPANY CAS, contact CAS and bounded/filtered tenant search now have reviewed required proofs; independent customer/contact ID and count oracle added. Strict signed actor variant, deterministic distinct-actor contact race and persisted per-variant evidence/independent review remain open. |
| CORE-CRM-03 | 2 | 0 | Старая привязка к consent ошибочна; заказ связан с IAM buyer, не прямо с CRM customer/contract; нужен контракт архивации и hash заказа. |
| CORE-CRM-04 | 3 | 0 | Lifecycle, request replay/conflict, inactive/foreign assignee and terminal races bound. Added independent persisted row and ordered event version/actor oracle. Strict signed actor variant, observed PostgreSQL lock edge and durable per-variant evidence/independent review remain open. |
| CORE-CAT-01 | 1 | 0 | Дополнить точные price/quantity bounds, invalid currency и negative zero-effect oracles. |
| CORE-CAT-02 | 1 | 0 | Catalog CAS сам по себе не доказывает коммерческую цену; проверить обе истории и old-order hash при drift. |
| CORE-CAT-03 | 1 | 0 | В том же классе есть receipt-first; stocktake race и обе стороны всех конфликтов требуют отдельной привязки. |
| CORE-STO-01 | 1 | 0 | Resume выполняется publish с актуальной версией; отдельно revoked role, inactive workspace и tenant. |
| CORE-STO-02 | 1 | 1 | У price update CAS/no-op, а не универсальный request-key receipt; привязать hide и invalid product. |
| CORE-STO-03 | 1 | 0 | Оба теста кандидаты; доказать именно publication и оба управляемых порядка pause × checkout. |
| CORE-SAL-01 | 1 | 0 | Сквозной happy path из старой карты не доказывает конфликт ключа; отдельно lost response и process restart. |
| CORE-SAL-02 | 2 | 3 | Старая привязка к duplicate checkout не покрывает stale price/pause; отдельно verified QR и обычный route. |
| CORE-SAL-03 | 1 | 2 | Кандидаты вызывают внутренние методы; нужен verified facade, multi-line snapshot и один склад в strict mode. |
| CORE-SAL-04 | 1 | 1 | Shortage/outer rollback не равны hard crash; подтвердить last-line failure и отсутствие всех success-эффектов. |
| CORE-SAL-05 | 2 | 0 | Deterministic hot-SKU A/B winner schedules with exact insufficient inventory denial, replay and multi-line rollback; PostgreSQL execution and strict warehouse scope variants pending. |
| CORE-SAL-06 | 1 | 2 | Four deterministic STANDARD order cancel/confirm and cancel/fulfill commit orders, exact loser denial and terminal replay; strict pickup route and durable SQL artifacts remain open. |
| CORE-SAL-07 | 1 | 0 | Есть последовательный picked-deny; не найден самостоятельный детерминированный pick × cancel в обоих порядках. |
| CORE-SAL-08 | 1 | 0 | SQL fixture proof-mode допустим для локального fence; полный путь должен создавать mode через verified QR checkout. |
| CORE-SAL-09 | 3 | 0 | Strict QR list-price generic-first rollback and negotiated-price pickup-first commit schedules implemented with actual PostgreSQL blocking-edge verification, exact route denial and joined receipt/credential/reservation/movement/event SQL oracle; new exact-SHA execution and persisted variant SQL artifacts pending. |
| CORE-SAL-10 | 2 | 1 | Старая привязка к picked cancel неверна; квалифицировать strict flag и оба revoke orders для каждой операции. |
| CORE-INV-01 | 1 | 1 | Один same-key movement не покрывает transfer/stocktake; расширить реальные команды и ledger baseline. |
| CORE-INV-02 | 1 | 0 | Отличать per-page REPEATABLE_READ и durable cursor от tenant-wide immutable snapshot; foreign/empty/end cases. |
| CORE-QR-01 | 1 | 1 | Стабильный reprint недостаточен; два revoke × checkout schedules и exact committed replay. |
| CORE-QR-02 | 1 | 0 | Старая привязка проверяет visibility без bytes; negative storage invocation и public derivative отделить от original. |
| CORE-QR-03 | 2 | 0 | Старая привязка к private order read не относится к regional advisory; проверить zero reservation и отсутствие warehouse leakage. |
| CORE-QR-04 | 1 | 2 | Основной entrypoint checkoutVerified; email-first checkout по умолчанию закрыт; price race отдельно. |
| CORE-QR-05 | 1 | 0 | Добавить точную привязку reject, self-accept, request conflict и конкурентный revision CAS. |
| CORE-QR-06 | 1 | 0 | Accepted happy path не доказывает разные ключи/namespace/restart; scope receipt tenant+key, quote uniqueness отдельно. |
| CORE-QR-07 | 3 | 0 | Pending proposal withdrawal versus accept+checkout, buyer suspension/deletion versus quote checkout, actual deadline crossing while PostgreSQL checkout waits, terminal proposal denial and exact replay implemented. Exact cutoff equality, live QR generation revocation semantics for already accepted quotes, persisted independent variant artifacts and new exact-SHA PostgreSQL execution remain open. No post-AGREED WITHDRAW transition exists under QR-04. |
| CORE-PICK-01 | 1 | 1 | Полный pick/ready/no early debit есть как кандидат; сохранить отдельный incomplete-pick отрицательный oracle. |
| CORE-PICK-02 | 5 | 0 | Existing credential lifecycle cases plus new signed verified checkout, preview, tenant/warehouse/permission/expiry denials and REPEATABLE READ full-row zero-effect oracle. New exact-SHA execution, strict configuration and persisted per-variant evidence/independent review remain pending. |
| CORE-PICK-03 | 1 | 1 | Issue-only не доказывает debit; reissue через issue с новым ключом; старый proof, replay и unique receipt. |
| CORE-PICK-04 | 1 | 1 | Двухпоточный scan не равен two-JVM; добавить revoke-first и handover-first, account и permission variants. |
| CORE-PICK-05 | 1 | 0 | Реальные Runtime.halt workers существуют; отдельно SQL fault при receipt/credential и run logs с кодами выхода. |
| CORE-RET-01 | 1 | 0 | Capacity учитывает все незакрытые claims кроме REJECTED/CANCELLED_BY_BUYER; проверить состояния и independent sum. |
| CORE-RET-02 | 1 | 1 | Review не равен physical reception; proof issue/consume, wrong warehouse, replay и no early stock. |
| CORE-RET-03 | 1 | 3 | Связать RESTOCK movement по posting.movement_id; QUARANTINE отдельный ledger, WRITE_OFF без sellable credit. |
| CORE-RET-04 | 24 | 2 | E.6C/v3 56/56 PASS and target/full/global evidence on d14234a5282f1ec625606e8b2b414256894fdeee. E.7A adds independent BSR §14.3 original posting, fulfilled capacity, intake and terminal movement/event linkage plus zero invoices at return checkpoints; v4 exact-SHA qualification pending. A/B/AB distinct-grant variant, inactive workspace denial, full checkpoint/variant manifest and independent review remain open. SUPPORTING_PARTIAL intentional. |
| CORE-RET-05 | 1 | 0 | Two-JVM duplicate не заменяет crash; добавить reception duplicate и исходный COMPLETED hash. |
| CORE-CRM-05 | 1 | 0 | Проверить оба независимых CRM_READ/SALES_ORDER_READ и отсутствие infer-by-email; source test body не заменяет run. |
| CORE-CRM-06 | 1 | 0 | Последовательный dispute supporting; confirm × revoke не равен orderHistory × revoke; read linearization отдельно. |
| BSR-TASK-01 | 1 | 0 | Full semantic variant and oracle review pending |
| BSR-TASK-02 | 1 | 0 | Full semantic variant and oracle review pending |
| BSR-FILES-01 | 3 | 0 | Review staged upload/scan and denial before storage I/O across foreign/private/quarantine; connect actual browser gallery/upload if exposed. No external production URL claim. |
| BSR-FX-01 | 4 | 0 | Confirm current strict profile, populated admission and actual negative media/storage invocation; no AUTO activation or payment expansion. |
| BSR-FIN-01 | 2 | 0 | Review invoice oracle fields and no PAID/REFUNDED or money events across all relevant transitions incl. quarantine terminal resolution; no payment implementation in MVP. |
| CORE-XD-01 | 1 | 0 | BUS использует new VerifiedActor, обычную TASK и email-first checkout; CRM buyer link, cancellation и signed chain не доказаны одним journey. |
| CORE-XD-02 | 1 | 4 | Два маршрута существуют, decoder stub; tenant/email/warehouse setup через SQL/repos; нет WRITE_OFF полного J1. |
| CORE-XD-03 | 2 | 0 | Старая привязка к negotiated happy path неверна; собрать A/B/AB по всем owner reads/list/count/history/bytes. |
| CORE-XD-04 | 0 | 0 | Reconcile historical orders/link/receipt/stock before-after hashes and restart/replay across exact supported baselines. |
| CORE-XD-05 | 0 | 1 | Unexpected skip review and per-ID business evidence acceptance; business/consolidated/production remain HOLD. |

## Scope and decision
R1A reconciliation complete. R1B and R1G selective source body review completed for signed onboarding, location concurrency, public PNG, currency gate and negative invoice oracles. Other methods are verified execution anchors, not full source/body reviews. Do not promote canonical FAS106 or any BSR solely from this crosswalk. R1B next: review and execute only missing variants, including independent durable per-variant SQL evidence, actor and restart where required; R1C–R1H parallel review from existing evidence first. No new feature, backend code, workflow or acceptance criteria changes. Production and business/consolidated admission HOLD. Global 691 REVIEW_REQUIRED skip entries need semantic classification; alternative execution does not approve skip. Physical QR scan, real public URL and user UAT remain open.

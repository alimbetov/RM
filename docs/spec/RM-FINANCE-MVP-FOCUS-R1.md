# RM-FINANCE-MVP-FOCUS-R1 — existing Finance overview (read-only)

Owner clarification CR-MVP-FINANCE-FOCUS-01-R1, 2026-12-09. Branch base_dev. Baseline `293993c01069dd5f856f4c5a578eb4424fcb4383`. Supersedes the earlier proposed settlement scope; no Finance feature implementation authorized.

| Existing capability | Owner | GAZ review |
|---|---|---|
| Money / BigDecimal | Finance shared type | Same-currency arithmetic, precision, no float conversion |
| Official NBRK rate | FX OfficialCurrencyRateController | Existing GET exact date, official provenance, missing date 404, no fallback |
| NBRK revision history | FX NbrkRateSnapshotReader | Existing GET revisions, immutable ordering, absent date empty |
| Tenant currency policy | Existing IAM/FX owners | Review existing read and policy constraints, no new writes/activation |
| Order price and history | Sales | Immutable accepted price/currency, ordered history, tenant/grant scope |
| BOOKED analytics | Intelligence | Read existing approved metrics; no payment or cash inference |

No new routes, UI feature, DDL, invoice/payment/settlement/receivables, financial ledger, refund, bank connection or auto repricing. Preserve existing `crm.fin_invoice` migration and mandatory BSR-FIN-01 negative finance oracle: physical fulfill/return must not infer payment/refund or mutate invoice unexpectedly. FIN-01..04 and SAL-07 historical planned requirements stay parked; BSR-FIN-02 remains POST_MVP. Marketing and Subscription remain parked. Review current contracts and actual artifacts; repair confirmed defects only; accept only applicable per-operation FAS evidence. Existing two official rate GETs historically admitted; do not count them again. No new module closure or production claim. GAZ order: cleanup regression recovery -> exact-SHA -> existing FX/read and BOOKED evidence reconciliation -> Tasks and residual MVP closure.

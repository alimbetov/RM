# RM-FINANCE-MVP-FOCUS-R1 — Financial settlement for RM Business

Owner decision: CR-MVP-FINANCE-FOCUS-01 (2026-12-09). Branch base_dev. Baseline `dc0798c2f0208a0f6344325cb930736bdcf3191b`. Scope: staged design/implementation after contract review; NOT EXECUTED; production HOLD.

## Existing source and gap

- `kz.rm.finance.Money`: amount and ISO Currency; same-currency addition only.
- Existing `crm.fin_invoice`: tenant+id PK, tenant+order FK, unique tenant+document_no, amount >=0, currency CHAR(3), DRAFT/ISSUED/VOID, row_version. Existing migration must remain immutable.
- Sales owns immutable order price, Inventory owns physical stock, FX owns exchange rate, Intelligence owns BOOKED read projections. Finance owns actual invoice/payment/settlement facts, not sales or stock state.
- No standalone Finance controller, invoice lifecycle service, payment/allocation service or receivables read API verified in current tree.
- BSR-FIN-01: physical fulfill/return does not create invoices/payments/refunds or infer PAID/REFUNDED. Review existing negative finance tests before changing any owner behavior. BSR-FIN-02 historical post-MVP classification is not a proof; explicitly reconcile the newly selected bounded variants.

## Minimal approved target

| Phase | Scope | Acceptance |
|---|---|---|
| FIN.MVP.00 | Current source, BSR-FIN-01, tenant grants, existing schema and immutable order price contract | Evidence-backed gap list, exact proposed command/read contracts, migration and rollback strategy, no new runtime behavior |
| FIN.MVP.01 / FIN-01 | Order-linked invoice draft/issue/void | Tenant/order scope, stable document number, pinned order amount/currency, CAS, idempotency, immutable issued values; no void of allocated invoice |
| FIN.MVP.02 / FIN-02 | Manual recorded payment and explicit allocation, including partial payment | No real money movement; amount >0, same currency, no over-allocation, tenant ownership, independent actor authorization, idempotent receipt, both commit orders and rollback |
| FIN.MVP.03 / FIN-03 | Append-only financial event history and explicit reversal/correction, read-only reconciliation | Never delete posted facts; exact replay, no negative outstanding, independent SQL sums, no automatic refund from physical return |
| FIN.MVP.04 / FIN-04 | Order-linked finance read and audit; invoice/payment list and outstanding receivables | Tenant/role filters, stable ordering, consistent invoice/paid/outstanding values, no side effects or PII leak |
| FIN.MVP.Q | H2 + real PostgreSQL, populated upgrade, HTTP contract and operation evidence | Both tenants, revoke/command races, concurrent same-key, same invoice competing allocation, failed commit/retry, audit, exact-SHA strict qualification, per-operation FAS |

State dimensions remain independent: order COMPLETED is not invoice ISSUED or payment recorded; return is not refund. Payment status derived from valid posted allocations minus explicit reversals, not from order status or manual status update. All amount/currency, precision, rounding and tenant grants must be fixed in FIN.MVP.00 contract; no currency conversion in this slice. No implicit receipt creation or release of stock by Finance.

## Explicit exclusions

No acquiring, bank connectivity, real money transfer, automatic refund, tax invoice/fiscal certification, general ledger/double-entry accounting, multi-currency allocation, external fiscal integration, Marketing or Subscription. No rewriting existing migration, no dropping parked tables or historical data. No production activation or modification to mandatory CI/security gates. Existing 77 FAS operations remain intact; new operations only after scoped contract and actual evidence. Existing Tasks/Radar and MVP release gaps continue to closure.

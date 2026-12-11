# BUY-P03 — Checkout

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Количество, подтверждение цены. Количество, review цены, checkout.

Тип: form. Рабочие места (кандидаты, не IAM grants): WP-12. UI path OPEN. Вход: BUY-P01, BUY-P05. Выход: BUY-P08, BUY-P07. BSR candidates: BSR-FX-01, CORE-CAT-02, CORE-IAM-05, CORE-QR-01, CORE-QR-04, CORE-QR-06, CORE-QR-07, CORE-SAL-01, CORE-SAL-02, CORE-STO-03, CORE-XD-02.

## Предметный инвариант
QR и accepted quote различны; не резервировать локально.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| checkoutQr | POST /api/v1/buyer/checkout/qr | rm-native-commerce-v1.openapi.json | OPEN — not public inference |
| checkoutAcceptedQuote | POST /api/v1/buyer/tenants/{tenantId}/quotes/{quoteId}/checkout | rm-native-commerce-v1.openapi.json | OPEN — not public inference |

Actions: BUY-P03.checkoutAcceptedQuote, BUY-P03.checkoutQr. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

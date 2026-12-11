# BUY-P08 — Карточка

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Детали, состояние. Карточка, строки, упаковка.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-12. UI path OPEN. Вход: BUY-P07. Выход: BUY-P09, BUY-P10, BUY-P11, BUY-P12. BSR candidates: CORE-PICK-05, CORE-QR-04, CORE-RET-01, CORE-SAL-01, CORE-XD-03.

## Предметный инвариант
Packaging decision отдельное согласование.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| readBuyerOrderByQr | GET /api/v1/buyer/orders/by-qr/{publicRef} | rm-native-commerce-v1.openapi.json | OPEN — not public inference |
| listBuyerOrderPackaging | GET /api/v1/buyer/orders/{publicRef}/packaging | rm-native-commerce-v1.openapi.json | OPEN — not public inference |
| decideOrderPackaging | POST /api/v1/buyer/orders/{publicRef}/packaging/{serviceLineId}/decision | rm-native-commerce-v1.openapi.json | OPEN — not public inference |

Actions: BUY-P08.readBuyerOrderByQr. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

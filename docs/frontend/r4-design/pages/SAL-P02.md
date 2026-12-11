# SAL-P02 — Карточка

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Позиции, суммы, состояние. Карточка, строки, итог, упаковка.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-04, WP-02. UI path OPEN. Вход: SAL-P01, CRM-P12. Выход: SAL-P04, SAL-P05, SAL-P06, SAL-P07, SAL-P08. BSR candidates: BSR-FIN-01, BSR-FX-01, CORE-CAT-02, CORE-CRM-03, CORE-PICK-05, CORE-QR-06, CORE-RET-05, CORE-SAL-01, CORE-SAL-02, CORE-SAL-03, CORE-SAL-04, CORE-SAL-05, CORE-SAL-07, CORE-SAL-08, CORE-XD-03, CORE-XD-04.

## Предметный инвариант
Неизменяемый commercial snapshot; OIDC не fallback при отказе.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| rmOidcSellerOrderDetail | GET /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId} | rm-oidc-commercial-v1.openapi.json | SALES_ORDER_READ |
| getSellerOrder | GET /api/v1/tenants/{tenantId}/sales/orders/{orderId} | rm-native-commerce-v1.openapi.json | SALES_ORDER_READ |
| listSellerOrderPackaging | GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging | rm-native-commerce-v1.openapi.json | SALES_PACKAGING_MANAGE |
| offerOrderPackaging | POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging | rm-native-commerce-v1.openapi.json | SALES_PACKAGING_MANAGE |

Actions: SAL-P02.getSellerOrder. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

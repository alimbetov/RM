# SAL-P06 — Исполнение

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Допустимое завершение. Допустимое исполнение, результат.

Тип: panel. Рабочие места (кандидаты, не IAM grants): WP-04. UI path OPEN. Вход: SAL-P02. Выход: SAL-P07, PCK-P01. BSR candidates: BSR-FIN-01, CORE-SAL-06, CORE-SAL-08, CORE-SAL-09, CORE-SAL-10.

## Предметный инвариант
Не обходить физическую комплектацию альтернативным transport.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| rmOidcSellerFulfill | POST /api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}/fulfill | rm-oidc-commercial-v1.openapi.json | INVENTORY_FULFILL, SALES_ORDER_FULFILL |
| fulfillSellerOrder | POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/fulfill | rm-native-commerce-v1.openapi.json | INVENTORY_FULFILL, SALES_ORDER_FULFILL |

Actions: SAL-P06.fulfillSellerOrder. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

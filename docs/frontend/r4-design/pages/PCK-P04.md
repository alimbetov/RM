# PCK-P04 — Выполнение

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Start/confirm line/ready. Start, confirm line, ready.

Тип: panel. Рабочие места (кандидаты, не IAM grants): WP-08. UI path OPEN. Вход: PCK-P03. Выход: PCK-P03, HND-P01. BSR candidates: CORE-IAM-06, CORE-PICK-01, CORE-SAL-07, CORE-SAL-10, CORE-XD-02.

## Предметный инвариант
Ready только после owner проверки.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| confirmPickedLine | POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/lines/{lineId}/confirm | rm-native-picking-v1.openapi.json | INVENTORY_STOCK_READ, SALES_ORDER_CONFIRM |
| markPickingReady | POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/ready | rm-native-picking-v1.openapi.json | INVENTORY_STOCK_READ, SALES_ORDER_CONFIRM |
| startPicking | POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/start | rm-native-picking-v1.openapi.json | INVENTORY_STOCK_READ, SALES_ORDER_CONFIRM |

Actions: PCK-P04.confirmPickedLine, PCK-P04.markPickingReady, PCK-P04.startPicking. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

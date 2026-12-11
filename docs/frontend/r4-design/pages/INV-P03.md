# INV-P03 — Движения

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Фильтр, история. Журнал движений и документы.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-06, WP-07. UI path OPEN. Вход: INV-P02. Выход: INV-P06, INV-P09. BSR candidates: CORE-INV-01, CORE-PICK-04, CORE-PICK-05, CORE-RET-03, CORE-RET-04, CORE-RET-05, CORE-SAL-05, CORE-SAL-09, CORE-XD-04.

## Предметный инвариант
Движение не заменяет durable документ.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| searchInventoryStockMovements | GET /api/v1/tenants/{tenantId}/inventory/movements | rm-native-foundation-v1.openapi.json | INVENTORY_STOCK_READ |

Actions: INV-P03.searchInventoryStockMovements. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

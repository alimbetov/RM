# INV-P01 — Остатки

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Поиск по товару/складу. Реестр остатков, склад/товар.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-06, WP-07. UI path OPEN. Вход: RAD-P01. Выход: INV-P02, INV-P03, INV-P04, INV-P07. BSR candidates: CORE-INV-02, CORE-PICK-01, CORE-SAL-04, CORE-SAL-05.

## Предметный инвариант
Не агрегировать первую страницу как полный склад.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| searchInventoryStockPositions | GET /api/v1/tenants/{tenantId}/inventory/positions | rm-native-foundation-v1.openapi.json | INVENTORY_STOCK_READ |

Actions: INV-P01.searchInventoryStockPositions. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

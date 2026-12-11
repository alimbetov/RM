# INV-P16 — Резервы

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Поиск, статус, заказы. Резервы, события, ссылки.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-06, WP-04. UI path OPEN. Вход: INV-P02, SAL-P04. Выход: SAL-P02, INV-P02. BSR candidates: CORE-INV-02, CORE-ORG-01, CORE-SAL-03, CORE-SAL-04, CORE-SAL-06.

## Предметный инвариант
Reserve access не общий order access.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| listInventoryReservations | GET /api/v1/tenants/{tenantId}/inventory/reservations | rm-native-foundation-v1.openapi.json | INVENTORY_STOCK_READ |
| getInventoryReservation | GET /api/v1/tenants/{tenantId}/inventory/reservations/{reservationId} | rm-native-foundation-v1.openapi.json | INVENTORY_STOCK_READ |
| getInventoryReservationEvents | GET /api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}/events | rm-native-foundation-v1.openapi.json | INVENTORY_STOCK_READ |

Actions: INV-P16.getInventoryReservation, INV-P16.getInventoryReservationEvents, INV-P16.listInventoryReservations. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

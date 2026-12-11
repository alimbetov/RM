# INT-P08 — Детализация

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Источник, период. Metric query и movements.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-11. UI path OPEN. Вход: INT-P01, INT-P05, INT-P06. Выход: INT-P09, INT-P10. BSR candidates: нет прямых; semantic review.

## Предметный инвариант
Только поддержанные metric ids; не произвольный SQL.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| rmIntMovementSummary | GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/movement-summary | rm-native-intelligence-v1.openapi.json | INVENTORY_STOCK_READ, ORGANIZATION_LOCATION_READ |
| rmIntMetricQuery | POST /api/v1/tenants/{tenantId}/intelligence/metrics/query | rm-native-intelligence-v1.openapi.json | OPEN — not public inference |

Actions: INT-P08.rmIntMetricQuery, INT-P08.rmIntMovementSummary. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

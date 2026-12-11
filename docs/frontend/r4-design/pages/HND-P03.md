# HND-P03 — Выдача

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Complete. Подтверждение физической выдачи.

Тип: dialog. Рабочие места (кандидаты, не IAM grants): WP-09. UI path OPEN. Вход: HND-P02. Выход: HND-P04. BSR candidates: BSR-FIN-01, CORE-IAM-06, CORE-PICK-03, CORE-PICK-04, CORE-PICK-05, CORE-SAL-08, CORE-SAL-09, CORE-SAL-10, CORE-XD-01, CORE-XD-02.

## Предметный инвариант
Одна выдача, одно списание.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| completePickupHandover | POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete | rm-native-handover-v1.openapi.json | INVENTORY_FULFILL, SALES_ORDER_FULFILL |

Actions: HND-P03.completePickupHandover. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

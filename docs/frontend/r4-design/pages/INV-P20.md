# INV-P20 — Настройки

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Учётная политика. Учетная политика, initialize/approval.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-01, WP-06. UI path OPEN. Вход: SET-P01, INV-P01. Выход: INV-P01. BSR candidates: нет прямых; semantic review.

## Предметный инвариант
Не менять исторический costing.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| rmInventoryOperationalSettings | GET /api/v1/tenants/{tenantId}/inventory/settings | rm-native-reference-settings-v1.openapi.json | INVENTORY_SETTINGS_MANAGE |
| rmInitializeInventorySettings | POST /api/v1/tenants/{tenantId}/inventory/settings/initialize | rm-native-reference-settings-v1.openapi.json | INVENTORY_SETTINGS_MANAGE |
| rmApproveInventoryCostPolicy | PUT /api/v1/tenants/{tenantId}/inventory/settings/cost-policy | rm-native-reference-settings-v1.openapi.json | INVENTORY_SETTINGS_MANAGE |

Actions: INV-P20.rmApproveInventoryCostPolicy, INV-P20.rmInitializeInventorySettings, INV-P20.rmInventoryOperationalSettings. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

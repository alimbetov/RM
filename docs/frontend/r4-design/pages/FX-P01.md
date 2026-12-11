# FX-P01 — Валютная политика

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Просмотр/настройка. Политика, anchor, initialization.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-01, WP-05. UI path OPEN. Вход: SET-P01. Выход: FX-P02, FX-P03, FX-P04. BSR candidates: BSR-FX-01.

## Предметный инвариант
Не устанавливать произвольный default.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| getCurrencyPolicy | GET /api/v1/tenants/{tenantId}/organization/currency-policy | rm-native-foundation-v1.openapi.json | TENANT_RBAC_MANAGE |
| initializeCurrencyPolicy | POST /api/v1/tenants/{tenantId}/organization/currency-policy/initialize | rm-native-foundation-v1.openapi.json | TENANT_RBAC_MANAGE |
| setPricingAnchor | PUT /api/v1/tenants/{tenantId}/organization/currency-policy/pricing-anchors/{currency} | rm-native-foundation-v1.openapi.json | TENANT_RBAC_MANAGE |

Actions: FX-P01.getCurrencyPolicy, FX-P01.initializeCurrencyPolicy, FX-P01.setPricingAnchor. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

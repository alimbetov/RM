# FX-P09 — Governance

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Только утверждённые операции. Симуляция, policy versions, drafts.

Тип: hold. Рабочие места (кандидаты, не IAM grants): WP-01, WP-05. UI path OPEN. Вход: FX-P01. Выход: FX-P04. BSR candidates: нет прямых; semantic review.

## Предметный инвариант
AUTO отдельное согласование; без активации.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| listFxAutoActivations | GET /api/v1/tenants/{tenantId}/fx/auto/activations | rm-native-foundation-v1.openapi.json | TENANT_RBAC_MANAGE |
| listFxAutoOwnDrafts | GET /api/v1/tenants/{tenantId}/fx/auto/policy-revisions | rm-native-foundation-v1.openapi.json | STOREFRONT_OFFER_MANAGE, TENANT_RBAC_MANAGE |
| approveFxAutoDraft | POST /api/v1/tenants/{tenantId}/fx/auto/approvals | rm-native-foundation-v1.openapi.json | STOREFRONT_OFFER_MANAGE, TENANT_RBAC_MANAGE |
| createFxAutoPolicyRevision | POST /api/v1/tenants/{tenantId}/fx/auto/policy-revisions | rm-native-foundation-v1.openapi.json | STOREFRONT_OFFER_MANAGE, TENANT_RBAC_MANAGE |
| revokeFxAutoConsent | POST /api/v1/tenants/{tenantId}/fx/auto/revocations | rm-native-foundation-v1.openapi.json | TENANT_RBAC_MANAGE |
| simulateFxAutoPolicy | POST /api/v1/tenants/{tenantId}/fx/auto/simulations | rm-native-foundation-v1.openapi.json | STOREFRONT_OFFER_MANAGE, TENANT_RBAC_MANAGE |

Actions: FX-P09.approveFxAutoDraft, FX-P09.createFxAutoPolicyRevision, FX-P09.listFxAutoActivations, FX-P09.listFxAutoOwnDrafts, FX-P09.revokeFxAutoConsent, FX-P09.simulateFxAutoPolicy. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

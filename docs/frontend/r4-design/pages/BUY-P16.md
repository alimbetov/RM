# BUY-P16 — Связи с предприятиями

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Consent/dispute/revoke. Связи с предприятиями, consent/dispute/revoke.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-12. UI path OPEN. Вход: BUY-P17. Выход: BUY-P17. BSR candidates: CORE-CRM-05, CORE-CRM-06, CORE-IAM-05.

## Предметный инвариант
Связь не маркетинговое согласие.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| crmOwnLinks | GET /api/v1/buyer/crm-links | rm-native-crm-v1.openapi.json | OPEN — not public inference |
| crmconfirmLink | POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/confirm | rm-native-crm-v1.openapi.json | OPEN — not public inference |
| crmdisputeLink | POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/dispute | rm-native-crm-v1.openapi.json | OPEN — not public inference |
| crmrevokeLink | POST /api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/revoke | rm-native-crm-v1.openapi.json | OPEN — not public inference |

Actions: BUY-P16.crmOwnLinks, BUY-P16.crmconfirmLink, BUY-P16.crmdisputeLink, BUY-P16.crmrevokeLink. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

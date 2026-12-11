# RET-P04 — Решение

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Approve/reject. Approve/reject.

Тип: dialog. Рабочие места (кандидаты, не IAM grants): WP-04, WP-10. UI path OPEN. Вход: RET-P03, RET-P02. Выход: RET-P02, RET-P05. BSR candidates: CORE-RET-02.

## Предметный инвариант
Approval не прием; reject no stock effect.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| approveReturn | POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/approve | rm-native-returns-v1.openapi.json | SALES_RETURN_REVIEW |
| rejectReturn | POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/reject | rm-native-returns-v1.openapi.json | SALES_RETURN_REVIEW |

Actions: RET-P04.approveReturn, RET-P04.rejectReturn. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

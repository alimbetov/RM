# NTF-P04 — Подтверждение

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
ACK. Mark read, refresh count.

Тип: dialog. Рабочие места (кандидаты, не IAM grants): WP-01..13. UI path OPEN. Вход: NTF-P03. Выход: NTF-P01, NTF-P03. BSR candidates: нет прямых; semantic review.

## Предметный инвариант
Read не выполненная бизнес-задача.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| markNotificationRead | POST /api/v1/tenants/{tenantId}/notifications/{notificationId}/read | rm-native-notifications-v1.openapi.json | EVT_INBOX_READ, SALES_ORDER_READ |

Actions: NTF-P04.markNotificationRead. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

# INV-P04 — Приход

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Документ, строки. Приход, склад, строки, review.

Тип: form. Рабочие места (кандидаты, не IAM grants): WP-07. UI path OPEN. Вход: INV-P01. Выход: INV-P06, INV-P05. BSR candidates: CORE-CAT-03, CORE-INV-01, CORE-ORG-02, CORE-XD-01.

## Предметный инвариант
Атомарное отражение; без неподдержанного draft.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| receiveInventoryStock | POST /api/v1/tenants/{tenantId}/inventory/receipts | rm-native-foundation-v1.openapi.json | INVENTORY_RECEIVE |

Actions: INV-P04.receiveInventoryStock. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

# INT-P06 — Клиентская аналитика

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Утверждённые CRM-метрики. Customer 360, activity/contracts/orders/tasks.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-11, WP-03. UI path OPEN. Вход: CRM-P04. Выход: INT-P08, CRM-P04. BSR candidates: нет прямых; semantic review.

## Предметный инвариант
Scope каждой панели, privacy и enum review.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| rmIntCustomerActivity | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/activity | rm-native-intelligence-v1.openapi.json | CRM_READ, SALES_ORDER_READ, TASK_READ |
| rmIntCustomerContracts | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/contracts | rm-native-intelligence-v1.openapi.json | CRM_READ |
| rmIntCustomerOrderSummary | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/order-summary | rm-native-intelligence-v1.openapi.json | CRM_READ, SALES_ORDER_READ |
| rmIntCustomerOrders | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/orders | rm-native-intelligence-v1.openapi.json | CRM_READ, SALES_ORDER_READ |
| rmIntCustomerOverview | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/overview | rm-native-intelligence-v1.openapi.json | CRM_READ |
| rmIntCustomerTasks | GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/tasks | rm-native-intelligence-v1.openapi.json | CRM_READ, TASK_READ |

Actions: INT-P06.rmIntCustomerActivity, INT-P06.rmIntCustomerContracts, INT-P06.rmIntCustomerOrderSummary, INT-P06.rmIntCustomerOrders, INT-P06.rmIntCustomerOverview, INT-P06.rmIntCustomerTasks. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

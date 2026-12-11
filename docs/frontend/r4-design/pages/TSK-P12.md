# TSK-P12 — Recovery

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Stop/requeue/reassign. Unavailable queue, выбор recovery action, результат.

Тип: wizard. Рабочие места (предложение, не IAM grant): WP-02. UI path OPEN until D0 route review. Вход: TSK-P08, ORG-P17. Выход: TSK-P04, TSK-P08. BSR candidates: BSR-TASK-02.

## Поведение и инвариант
Stop/requeue/assign только по текущему состоянию; не выполнять все подряд.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| taskNativeUnavailable | GET /api/v1/tenants/{tenantId}/iam/responsibility/tasks | rm-native-tasks-v1.openapi.json | TASK_MANAGE, TASK_READ, TENANT_RBAC_MANAGE | Authored parameters/body/responses in contract-index.json; HOLD |
| taskNativeReconcile | POST /api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled | rm-native-tasks-v1.openapi.json | CRM_READ, TASK_MANAGE, TASK_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| taskNativeRecoveryRequeue | POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/requeue | rm-native-tasks-v1.openapi.json | TASK_MANAGE, TASK_READ, TENANT_RBAC_MANAGE | Authored parameters/body/responses in contract-index.json; HOLD |
| taskNativeRecoveryStop | POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/stop | rm-native-tasks-v1.openapi.json | TASK_MANAGE, TASK_READ, TENANT_RBAC_MANAGE | Authored parameters/body/responses in contract-index.json; HOLD |
| taskNativeRecoveryAssign | PUT /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/assignee | rm-native-tasks-v1.openapi.json | TASK_MANAGE, TASK_READ, TENANT_RBAC_MANAGE | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: TSK-P12.taskNativeReconcile, TSK-P12.taskNativeRecoveryAssign, TSK-P12.taskNativeRecoveryRequeue, TSK-P12.taskNativeRecoveryStop, TSK-P12.taskNativeUnavailable. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

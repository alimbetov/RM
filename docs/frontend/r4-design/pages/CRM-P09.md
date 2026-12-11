# CRM-P09 — Взаимодействия

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Create/complete/cancel. Взаимодействия, список/detail, assign/complete/cancel.

Тип: route. Рабочие места (предложение, не IAM grant): WP-03. UI path OPEN until D0 route review. Вход: CRM-P04. Выход: CRM-P10, TSK-P11. BSR candidates: BSR-TASK-01, BSR-TASK-02, CORE-CRM-01, CORE-CRM-04, CORE-XD-01.

## Поведение и инвариант
Не создавать задачу автоматически без owner результата.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| crmInteractionList | GET /api/v1/tenants/{tenantId}/crm/interactions | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionGet | GET /api/v1/tenants/{tenantId}/crm/interactions/{id} | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionHistory | GET /api/v1/tenants/{tenantId}/crm/interactions/{id}/history | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionCreate | POST /api/v1/tenants/{tenantId}/crm/interactions | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionCancel | POST /api/v1/tenants/{tenantId}/crm/interactions/{id}/cancel | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionComplete | POST /api/v1/tenants/{tenantId}/crm/interactions/{id}/complete | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmInteractionAssign | PUT /api/v1/tenants/{tenantId}/crm/interactions/{id}/responsible | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: CRM-P09.crmInteractionAssign, CRM-P09.crmInteractionCancel, CRM-P09.crmInteractionComplete, CRM-P09.crmInteractionCreate, CRM-P09.crmInteractionGet, CRM-P09.crmInteractionHistory, CRM-P09.crmInteractionList. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

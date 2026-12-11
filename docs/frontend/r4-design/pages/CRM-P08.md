# CRM-P08 — Карточка договора

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Детали, сроки, состояние, история. Договор, сроки, status, renew, history.

Тип: route. Рабочие места (предложение, не IAM grant): WP-03. UI path OPEN until D0 route review. Вход: CRM-P07. Выход: CRM-P04, CRM-P07. BSR candidates: CORE-CRM-03.

## Поведение и инвариант
Смена даты и lifecycle раздельно; не генерировать оплату/счета.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| crmContractGet | GET /api/v1/tenants/{tenantId}/crm/contracts/{id} | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContractHistory | GET /api/v1/tenants/{tenantId}/crm/contracts/{id}/history | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContractRenew | POST /api/v1/tenants/{tenantId}/crm/contracts/{id}/renew | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContractChangeDates | PUT /api/v1/tenants/{tenantId}/crm/contracts/{id}/dates | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContractChangeStatus | PUT /api/v1/tenants/{tenantId}/crm/contracts/{id}/status | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: CRM-P08.crmContractChangeDates, CRM-P08.crmContractChangeStatus, CRM-P08.crmContractGet, CRM-P08.crmContractHistory, CRM-P08.crmContractRenew. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

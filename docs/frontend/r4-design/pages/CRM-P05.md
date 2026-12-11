# CRM-P05 — Контакты

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Create/update/lifecycle. Контакты, create/edit, статус и история.

Тип: tab. Рабочие места (предложение, не IAM grant): WP-03. UI path OPEN until D0 route review. Вход: CRM-P04. Выход: CRM-P04. BSR candidates: CORE-CRM-01, CORE-CRM-02.

## Поведение и инвариант
Архивирование не удаление; не показывать PII вне scope.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| crmContactList | GET /api/v1/tenants/{tenantId}/crm/contacts | rm-native-crm-v1.openapi.json | CRM_PII_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContactGet | GET /api/v1/tenants/{tenantId}/crm/contacts/{id} | rm-native-crm-v1.openapi.json | CRM_PII_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContactHistory | GET /api/v1/tenants/{tenantId}/crm/contacts/{id}/history | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmContactStatus | GET /api/v1/tenants/{tenantId}/crm/contacts/{id}/status | rm-native-crm-v1.openapi.json | CRM_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| crmCreateContact | POST /api/v1/tenants/{tenantId}/crm/contacts | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmarchiveContact | POST /api/v1/tenants/{tenantId}/crm/contacts/{id}/archive | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmrestoreContact | POST /api/v1/tenants/{tenantId}/crm/contacts/{id}/restore | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |
| crmUpdateContact | PUT /api/v1/tenants/{tenantId}/crm/contacts/{id} | rm-native-crm-v1.openapi.json | CRM_WRITE | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: CRM-P05.crmContactGet, CRM-P05.crmContactHistory, CRM-P05.crmContactList, CRM-P05.crmContactStatus, CRM-P05.crmCreateContact, CRM-P05.crmUpdateContact, CRM-P05.crmarchiveContact, CRM-P05.crmrestoreContact. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

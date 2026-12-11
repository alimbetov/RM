# FIL-P06 — CRM attachments

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Upload/read/detach. Список attachments, upload/attach/download/detach.

Тип: tab. Рабочие места (предложение, не IAM grant): WP-03. UI path OPEN until D0 route review. Вход: CRM-P13. Выход: CRM-P04, FIL-P03. BSR candidates: BSR-FILES-01, CORE-XD-03.

## Поведение и инвариант
Private download по авторизации; detach не delete, OIDC/native строго отдельно.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| detachCustomerFile | DELETE /api/v1/tenants/{tenantId}/files/customer-attachments/{attachmentId} | rm-native-foundation-v1.openapi.json | FILES_DETACH | Authored parameters/body/responses in contract-index.json; HOLD |
| rmBinaryDownloadAttachment | GET /api/v1/binary/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content | rm-oidc-binary-v1.openapi.json | FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| readNativeCustomerAttachment | GET /api/v1/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content | rm-native-foundation-v1.openapi.json | FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| listCustomerFiles | GET /api/v1/tenants/{tenantId}/files/customers/{customerId}/attachments | rm-native-foundation-v1.openapi.json | FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| attachCustomerFile | POST /api/v1/tenants/{tenantId}/files/customer-attachments | rm-native-foundation-v1.openapi.json | FILES_ATTACH | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: FIL-P06.attachCustomerFile, FIL-P06.detachCustomerFile, FIL-P06.listCustomerFiles, FIL-P06.readNativeCustomerAttachment, FIL-P06.rmBinaryDownloadAttachment. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

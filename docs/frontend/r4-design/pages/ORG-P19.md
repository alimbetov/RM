# ORG-P19 — Передача владения

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Инициирование, принятие, отмена. Текущая передача, запрос, detail, accept/cancel.

Тип: wizard. Рабочие места (предложение, не IAM grant): WP-01. UI path OPEN until D0 route review. Вход: ORG-P01. Выход: ORG-P01. BSR candidates: нет прямых кандидатов; semantic review.

## Поведение и инвариант
Участники и смена владельца проверяются сервером; отдельное подтверждение.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| rmIamCancelOwnership | DELETE /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId} | rm-native-iam-access-v1.openapi.json | OPEN — not public inference | Authored parameters/body/responses in contract-index.json; HOLD |
| rmIamCurrentOwnership | GET /api/v1/tenants/{tenantId}/iam/ownership-transfers/current | rm-native-iam-access-v1.openapi.json | OPEN — not public inference | Authored parameters/body/responses in contract-index.json; HOLD |
| rmIamOwnershipDetail | GET /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId} | rm-native-iam-access-v1.openapi.json | OPEN — not public inference | Authored parameters/body/responses in contract-index.json; HOLD |
| rmIamRequestOwnership | POST /api/v1/tenants/{tenantId}/iam/ownership-transfers | rm-native-iam-access-v1.openapi.json | OPEN — not public inference | Authored parameters/body/responses in contract-index.json; HOLD |
| rmIamAcceptOwnership | POST /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}/accept | rm-native-iam-access-v1.openapi.json | OPEN — not public inference | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: ORG-P19.rmIamAcceptOwnership, ORG-P19.rmIamCancelOwnership, ORG-P19.rmIamCurrentOwnership, ORG-P19.rmIamOwnershipDetail, ORG-P19.rmIamRequestOwnership. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

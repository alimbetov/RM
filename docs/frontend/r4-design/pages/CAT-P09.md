# CAT-P09 — Галерея

Status: INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Not live UI. Source seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Цель и композиция
Добавление, замена, порядок, удаление. Галерея, upload, replace, reorder, detach.

Тип: tab. Рабочие места (предложение, не IAM grant): WP-05. UI path OPEN until D0 route review. Вход: CAT-P05. Выход: FIL-P03, CAT-P05. BSR candidates: BSR-FILES-01, CORE-QR-02.

## Поведение и инвариант
Native/OIDC не взаимозаменяемы; публичная публикация и private upload разные действия.

Desktop: основной контент по указанной композиции, действия рядом с объектом. Tablet/mobile: последовательные секции, фильтры в раскрываемой панели, таблица в карточки без потери полей/пагинации; модальные действия с возвратом focus. RM UI Kit tokens, ru/kk/en, keyboard/reduced motion. Конкретные размеры/visual parity и словарь полей OPEN.

## API / action candidates (disabled)
| operationId | method/path | Authored contract | Candidate permissions | UI binding |
|---|---|---|---|---|
| rmBinaryRevokeImage | DELETE /api/v1/binary/tenants/{tenantId}/catalog/public-images/{publicRef} | rm-oidc-binary-v1.openapi.json | CATALOG_WRITE, FILES_DETACH | Authored parameters/body/responses in contract-index.json; HOLD |
| getCatalogGallery | GET /api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery | rm-native-foundation-v1.openapi.json | CATALOG_READ, FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| rmBinaryPublishImage | POST /api/v1/binary/tenants/{tenantId}/catalog/items/{itemId}/public-images | rm-oidc-binary-v1.openapi.json | CATALOG_WRITE, FILES_ATTACH | Authored parameters/body/responses in contract-index.json; HOLD |
| addOrReplaceCatalogGalleryImage | POST /api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/images | rm-native-foundation-v1.openapi.json | CATALOG_READ, CATALOG_WRITE, FILES_ATTACH, FILES_READ, FILES_UPLOAD | Authored parameters/body/responses in contract-index.json; HOLD |
| removeCatalogGalleryImage | POST /api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/images/{imageId}/remove | rm-native-foundation-v1.openapi.json | CATALOG_READ, CATALOG_WRITE, FILES_DETACH, FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |
| beginCatalogMedia | POST /api/v1/tenants/{tenantId}/files/media/upload-intents | rm-native-foundation-v1.openapi.json | CATALOG_WRITE, FILES_UPLOAD | Authored parameters/body/responses in contract-index.json; HOLD |
| reorderCatalogGallery | PUT /api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/order | rm-native-foundation-v1.openapi.json | CATALOG_READ, CATALOG_WRITE, FILES_ATTACH, FILES_READ | Authored parameters/body/responses in contract-index.json; HOLD |

Action IDs: CAT-P09.addOrReplaceCatalogGalleryImage, CAT-P09.beginCatalogMedia, CAT-P09.getCatalogGallery, CAT-P09.removeCatalogGalleryImage, CAT-P09.reorderCatalogGallery, CAT-P09.rmBinaryPublishImage, CAT-P09.rmBinaryRevokeImage. Conditional/role candidates, request/response media, status and full referenced schemas: [contract index](../contract-index-d0-d3.json), keyed by operationId. No unreviewed frontend DTO aliases. Page-specific controls/columns must be selected from actual wire fields in next pass; no field mapping implied by schema extraction.

## UX states and acceptance draft
- Before load: skeleton or empty section, no active mutations; permission uncertainty fail closed. On access denial clear restricted content; 404 safe unavailable, distinguish no-results only when confirmed. On validation show only supported field/general errors; preserve non-sensitive draft. On conflict/timeout reopen authoritative object; do not blindly retry irreversible action. Treat statuses as conditional UX categories, actual HTTP mappings from contract index.
- Positive journey: authorized actor enters from listed source, performs only reviewed action (or navigates for composition), sees owner result, reopens target. Negative: unauthorized tenant/object, revoked grant, unsupported state; no persisted effect. Recovery: reload and lost response where applicable. Read-only views do not invent mutation cases.
- PFCM-01–20 individually assess applicability, required field/role/state evidence, actual browser + backend acceptance OPEN. No residual label in source does not prove completeness.

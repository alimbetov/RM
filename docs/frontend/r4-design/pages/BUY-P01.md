# BUY-P01 — Публичная карточка

INDIVIDUAL DESIGN DRAFT / HOLD. Baseline 3bcb223044556ef1ea2405b9cfd778a6703a9caf. Seed blob cbfecdbea4e2735825e2643a43930ffc6d6f8226.

## Назначение и композиция
Товар, цена. Публичная карточка, фото, цена.

Тип: route. Рабочие места (кандидаты, не IAM grants): WP-12. UI path OPEN. Вход: первичный вход. Выход: BUY-P02, BUY-P03, BUY-P04. BSR candidates: BSR-FILES-01, BSR-FX-01, CORE-QR-01, CORE-QR-02, CORE-QR-03, CORE-QR-04, CORE-XD-02, CORE-XD-03.

## Предметный инвариант
Не раскрывать seller private fields; revoked QR fail closed.

Desktop: основная область по композиции, review рядом с объектом. Mobile/tablet: последовательные секции, focus, фильтры в disclosure, карточки вместо широких таблиц без потери данных. RM UI Kit, ru/kk/en. Не сохранять секреты/proof/PII в persistent cache.

## API candidates (disabled)
| operationId | method/path | authored contract | candidate permissions |
|---|---|---|---|
| readPublicImage | GET /api/v1/public/storefront/images/{publicRef} | rm-public-storefront-v1.openapi.json | OPEN — not public inference |
| readPublicOffer | GET /api/v1/public/storefront/offers/{publicRef} | rm-public-storefront-v1.openapi.json | OPEN — not public inference |

Actions: BUY-P01.readPublicImage, BUY-P01.readPublicOffer. See [global seed](../design-seed-v1.json) for original IDs and conditional permissions. Exact UI field mapping and authored/actual wire parity OPEN. No invented contract.

## UX acceptance draft
Authorized actor opens fresh resource, checks scope/state, executes reviewed action (or navigates), reads persisted outcome and reopens. Denied/foreign/revoked scope: fail closed and no effect. Validation: preserve non-sensitive input and supported errors. Timeout/conflict: authoritative reread before repeat, distinguish failed from unknown outcome. Loading/empty/forbidden/error, keyboard and localizations. Assess PFCM-01–20 applicability. Actual browser/API evidence and visual wireframes OPEN.

No residual label does not prove completeness.

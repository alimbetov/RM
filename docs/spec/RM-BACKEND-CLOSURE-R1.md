# RM-BACKEND-CLOSURE-R1 — return to functional closure

Owner direction 2026-12-03: stop expansion of PERF (R7, Caffeine, partition DDL, Redis, RabbitMQ, metrics expansion). Preserve existing optimizations; repair regressions only. Base 0092eca50cc677134c48c193abf1c6ffe9474633. Module JUnit 47157134190 module-h2 failed testCompile: cache test tx declared inside inner scope. Minimal scope correction, no gate weakening. New SHA pending.

Route baseline: [matrix](../reviews/RM-BACKEND-CLOSURE-R1-ROUTE-BASELINE.md). 311 frozen native routes, 49 reviewed document operations, 262 structural drafts. Runtime MVC exporter adds per-operation controller, handler, request DTO, declared return type, transport admission, OpenAPI operation and explicit open business evidence fields. Do not infer service or permission from URL. Public and OIDC contracts separate. No claim of complete semantic reconciliation.

Execution order: P0 restore compilation and exact-SHA baseline; R1A reconcile IAM/KMS/Organization, CRM/Tasks and Catalog/Files/Storefront (prior work retained); R1B Sales/Inventory/FX; R1C QR/Picking/Handover/Returns; R1D Intelligence/Scheduler/Radar/Reporting/EVT only approved scope; R1Q positive and negative HTTP journeys, idempotency/CAS, authorization, DTO and error wire evidence. Each operation must link actual owner service, permission/object scope and executed tests before CLOSED. No new capability solely to fill matrix. Stable frontend contracts require explicit success/error/nullability/version/replay semantics. Production HOLD. No merge to main.

Open: semantic review, actual owner-service and permission mappings, per-operation evidence, public/OIDC reconciliation, actual CI pass on candidate. 

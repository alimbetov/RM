# RM-CRM-MVP-FINAL — Customer Lifecycle & Commercial Relationship Closure

Baseline 43bb35c608dedecff30d2035b814142f7a8c23e3: 26 successful push workflows observed; strict admission not inferred from push conclusions. Existing customer/contact/contract/category lifecycle, interactions, buyer-link and RBAC reused. No new requirements for identity deduplication or primary-contact policy assumed.

## F1/F2 — Consent/lifecycle transactional fence

Both keyed and legacy consent writes now lock the tenant-scoped customer then contact row and recheck active status before inserting immutable evidence. Keyed exact replay remains historical receipt retrieval, not renewed communication eligibility. Existing parent/contact archive/update lock ordering retained; keyed request stripe remains outermost. Four PostgreSQL scenarios prove both commit orders against customer and contact archive using actual pg_blocking_pids edges, no rejected event, historical replay and retry after restore. New methods mandatory in general exact-SHA PostgreSQL evidence. No migration, new endpoint or admission relaxation. Runtime NOT_EXECUTED for candidate SHA.

## Remaining scope

Review detail/edit metadata and search, identity duplicate policy within approved scope, interactions/follow-up and commercial history, employee responsibility, HTTP and OpenAPI completeness, cross-domain scenarios and exact-SHA closure. Tasks Kanban is a separate later package. CRM MVP remains OPEN.

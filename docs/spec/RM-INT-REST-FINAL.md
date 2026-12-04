# RM INT-REST.1 / INT-REST.3A — Native analytical read candidate

Qualification only. Three POST queries: metrics/query, conclusions/pattern, conclusions/factors under /api/v1/tenants/{tenantId}/intelligence. Native session, CSRF and existing owner authorization required. Explicit warehouses, existing metric scope validation, bounded windows and typed quality retained. No arbitrary source, projection mutation, cause automation or publication.

Native principal stays inside its writable READ_COMMITTED session transaction. The analytical admission joins that transaction; its existing independent read-only REPEATABLE_READ snapshot remains unchanged. Non-native callers still require no ambient transaction. Existing analytical authorization locks remain held until the session command ends.

Native inventory grows from 311 to 314 routes. Existing reviewed OpenAPI documents unchanged; generated structural contracts require semantic review. Runtime positive, deny, revocation, pool/lock and exact-SHA evidence pending. UP-24/26/27/28 remain open. Production HOLD.

## INT-REST.2A-B — bounded customer and warehouse views
Four GET routes added. Customer overview uses existing CRM read/PII authorization, paged interactions and current link; orders remain separate and require observed buyer lock hint plus confirmed mapping and sales read. Warehouse reads require location read, stock read and active assignment before any data query. No mixed-unit totals, no cost valuation, no historical coverage claim. Composite reads use existing RC semantics, not an atomic analytical snapshot. Native inventory 318. Runtime qualification pending. ABC/XYZ and Radar remain open.

## REST integrated Q0 — regression repair and positive view candidate
Observed H2 failure: negative admission counters stale at 311. Reconciled against 318 pinned routes, 311 session routes, 193 unsafe routes and 1140 negative checks. Added native MVC journey for actual tenant, company, warehouse, grant/scope assignment and revocation, missing customer, foreign actor and invalid pagination. Organization typed errors also apply to warehouse view. No security relaxation. Runtime execution on new SHA pending; source/workflow inventory drift separately open.

## Integrated REST Q1 — inventory reconciliation
Prior failures: source-schema, development-admission and impact-shadow. Reviewed three workflow changes: mandatory workforce/EVT and commerce evidence additions; all previous lines preserved in order. Seven source files reviewed: append-only 0294 (historical SQL prefix unchanged), business occurrence time vs physical recording time, tenant-specific order existence check, additive stocktake SQL qualification. Updated exact reviewed blob hashes only, preserved previous blobs and all gate policies. No workflow disabled, no evidence reuse, no runtime or production admission. Actual CI pending.

## Integrated REST Q2–Q3A — strict analytical date DTO
Defect: native preflight allowed only UUID lists and explicit FX targets, rejecting every valid PatternInput.anchors LocalDate array. Added exact DTO/field admission with canonical ISO date validation, non-null textual elements and maximum 12; existing unknown-field and list restrictions retained. Added direct preflight test and native MVC negative/valid-wire tenant authorization tests for pattern and metric. No routes or privileges added. Runtime qualification on new SHA pending.

## Integrated REST Q2–Q3B — recursive wire shape and structural schema
Canonical UUID and LocalDate checks unified across scalar and admitted list forms, including nested records. Added global shape-only test scanning every Native RequestBody record, recursive samples, nested @Valid and unknown fields. OpenAPI structural exporter carries list element constraints and explicit null-element rejection; analytical schema regression added. No new routes, no business authorization change. Samples are not positive business journeys; response DTO closure and runtime evidence remain open.

## Integrated REST Q2–Q3C.1 — analytical response structural contract
Explicit nullable response fields for analytical results/query evidence, factor-policy fields, measure currency and absent customer-buyer link. Missing evidence remains missing, not numeric zero. Structural schema fixes and BLOCKED decision const; mapper fixtures verify missing metric and blocked conclusion serialization. No runtime response changes, no broad nullability relaxation, no production admission. Full response review and real HTTP tests pending.

## Integrated REST Q2–Q3C.2-D.1 — explicit response serialization fixtures
Extended application-Jackson field allowlists for CRM customer/contact/link/order history, sales summary, inventory position/movement, organization location, FX approval receipt and task overdue page/cursor. Authorized PII and integrity digests remain intentional contract fields; no production response or permission changes. Reviewed additive confirmed buyer lookup and reconciled source inventory, preserving previous hash and HOLD. CRM populated upgrade Maven 429 and strict CRM skipped PERF cases remain open; no gate weakened. Runtime pending.

## REST D.2A/B and E foundation — recursive response inventory
Existing MVC/OpenAPI reconciliation now exports recursive response types, record fields and static exposure findings for each frozen Native route. Flags for JPA entities, opaque types, maps, binary/non-record types and sensitive names are review candidates, not proof of leakage or clearance. Explicit OPEN tenant/object/negative/revocation evidence and NOT_ASSERTED serialization evidence retained. Synthetic scanner regression and export coverage assertions added. No production changes; strict exposure allowlist and actual runtime remediation remain open.

## REST D.2C.1 — configured Jackson exposure candidate gate
Use the application mapper for MVC export; discover additional serializable record properties through configured introspection, classify explicit forbidden secret names separately, and fail integration export assertions on forbidden secret fields or JPA entities. Synthetic getter fixture verifies actual JSON disclosure and detection. Generic sensitive fields remain review candidates; custom serializers, binary, non-record and map contracts still require runtime qualification. No confirmed application leak or production DTO change asserted. CI pending.

## REST D.2C.2A — contextual exposure policy
Nine exact route/DTO/property rules for explicit CSRF, invitation and buyer proof issuance, own profile phone and FX integrity digests. Forbidden secret names cannot be overridden. Other sensitive fields remain REVIEW_REQUIRED. Approvals describe intended contract, not proof of authorization or runtime safety. No production response changes. Full inventory and remaining PII rules pending CI.

## FF-01A/B and FF-02A/B — bounded operational summaries
Two qualification-only GET routes: customer order-summary with explicit half-open creation-time interval <=366 days, grouped by current status and currency; current confirmed buyer link and account eligibility rechecked under existing account fence. No revenue/payment claim; absent link distinct from eligible empty cohort. SKU reservation-summary reads live balance and active reserve count/quantity/oldest creation in one SQL statement, verifies quantity reconciliation and reports nullable age for absent/future timestamp. Both enforce existing owner permissions and warehouse assignment. Native frozen routes 321, 314 session, 193 unsafe, 1149 negative checks. Existing REST unchanged. Added HTTP unlinked, foreign tenant, invalid interval and grant/scope denial cases. Positive populated aggregate SQL oracle and all exact SHA execution pending. No historical balance, turnover, ABC/XYZ or new feature activation claimed.

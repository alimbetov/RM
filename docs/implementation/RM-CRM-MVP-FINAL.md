# RM-CRM-MVP-FINAL — Customer Lifecycle & Commercial Relationship Closure

Baseline 43bb35c608dedecff30d2035b814142f7a8c23e3: 26 successful push workflows observed; strict admission not inferred from push conclusions. Existing customer/contact/contract/category lifecycle, interactions, buyer-link and RBAC reused. No new requirements for identity deduplication or primary-contact policy assumed.

## F1/F2 — Consent/lifecycle transactional fence

Both keyed and legacy consent writes now lock the tenant-scoped customer then contact row and recheck active status before inserting immutable evidence. Keyed exact replay remains historical receipt retrieval, not renewed communication eligibility. Existing parent/contact archive/update lock ordering retained; keyed request stripe remains outermost. Four PostgreSQL scenarios prove both commit orders against customer and contact archive using actual pg_blocking_pids edges, no rejected event, historical replay and retry after restore. New methods mandatory in general exact-SHA PostgreSQL evidence. No migration, new endpoint or admission relaxation. Runtime NOT_EXECUTED for candidate SHA.

## Remaining scope

Review detail/edit metadata and search, identity duplicate policy within approved scope, interactions/follow-up and commercial history, employee responsibility, HTTP and OpenAPI completeness, cross-domain scenarios and exact-SHA closure. Tasks Kanban is a separate later package. CRM MVP remains OPEN.

## F2A.1–F2A.5 initial vertical slice — category-scoped public unsubscribe

Explicit owner-approved CRM scope extension, not Marketing dispatch. Four stable opt-out categories: MARKETING, COMMERCIAL_OFFER, COMPANY_NEWS, PRODUCT_UPDATES. Legacy free-form purpose history remains intact; no implicit alias or transactional-notification consent conversion. Token issued only internally under CRM_WRITE and CRM_PII_READ. 256-bit random capability; persisted SHA-256 digest and token-keyed mailbox HMAC, tenant/contact/category composite scope. Mailbox mismatch fails closed, including after address change. Archive does not prevent opt-out. Old link can revoke again after a separate fresh authenticated grant; repeated requests while revoked append nothing. Shared row fence and monotonic microsecond ordering apply to authenticated and capability consent writes. No public grant, contact read or token issuance.

RFC 8058 POST accepts form-urlencoded and multipart One-Click. Isolated public chain, no session/cookie required, only exact POST route in qualification mode. GET cannot mutate. Invalid/stale/replayed tokens receive uniform no-content. Default disabled. No claim of actual DKIM sending or complete RFC/ingress qualification. Additive Liquibase 0289–0290; source inventory updated atomically. Three named service/HTTP tests added to mandatory PostgreSQL evidence. New SHA runtime NOT_EXECUTED.

Remaining F2A: public read-only preferences and unsubscribe-all, address-change consent invalidation/legacy purpose reconciliation, dispatch eligibility with current recipient evidence, sender headers/DKIM, token-path log redaction, ingress rate limits, independent JVM/revoke-grant concurrency and strict public API contract qualification. Do not enable publicly before these are reviewed. CRM profile changes and Kanban remain separate.

## F2A technical audit — mailbox and form admission

Reviewed SHA 01f3932f732f6f07d062a5600f6779c0384b4b49. HIGH: recipient capability was bound to exact mailbox but legacy grants were only contact-bound. Changing/removing email could carry consent to a different recipient. Corrected updateContact under existing parent/contact fence: compare decrypted previous email to new email, append negative evidence for all currently granted email purposes (including legacy free-form), in same transaction as PII update and history. No mutation or deletion of old consent events; unchanged email preserves grants; replay of old grant receipt cannot reactivate consent. Exact string comparison intentionally conservative. A fresh grant still requires authenticated command; an explicitly observed mailbox version for stale grant intent remains an open admission improvement.

MEDIUM: MVC String[] binding can convert comma-delimited form values. Inspect raw servlet parameter values instead and reject duplicate, comma-combined or query-string action. Expanded existing one-click HTTP test and added two mandatory lifecycle tests. No migration, new route or security-policy change. Runtime NOT_EXECUTED for new SHA.

Remaining: concurrent grant/revoke/address-change independent transaction evidence, stale grant intent binding, no-email grant handling and historic consent compatibility, public preferences/all-category opt-out, bounded ingress/rate limits, token log/error redaction, public contract and default-disabled tests, dispatch authorization and sender integration. Do not enable production.

## F2A.6/F2A.7 — preference centre and eligibility candidate

A distinct, independently issued preference capability in crm.email_preference_token prevents category-only links from acquiring wider authority. Additive migrations 0291/0292. GET preferences reads four category grant flags only, never PII or IDs; no writes. Form POST preferences accepts a unique nonempty subset of category codes to revoke, never grants; unsubscribe-all requires explicit action and revokes all four canonical categories atomically. Existing one-click route and token scope unchanged. All operations fence the same parent/contact and compare exact mailbox. Archived recipient can opt out. Old links remain valid for unchanged mailbox. Unknown legacy purpose codes deliberately not classified as marketing; dispatch must use the closed enum. An authorized isEligible probe checks active contact/customer, exact current mailbox, and current category grant; it is not an external send guarantee. No new sender, outbox or public mint. Production remains disabled. Two mandatory service/HTTP tests added; new SHA runtime NOT_EXECUTED.

Open: concurrent revoke/grant/mailbox change and rollback evidence, stale grant intent, public contract/rate limiting/error and log redaction, deployment integration, legacy classification, actual sending and DKIM. Separate token for preference centre is an architectural refinement to enforce least privilege.

## F2A MVP scope freeze — opt-out indicator on existing CRM lists

Owner requested no further marketing expansion; existing GET customers and GET contacts list responses now include hasEmailUnsubscriptions and emailUnsubscribedCategories. Per-contact projection is latest explicit negative event for one of the four canonical categories (not missing consent, not automatic CONTACT_EMAIL_CHANGED invalidation); customer projection is the distinct union across its contacts, including archived contacts. It signals at least one contact with an opt-out, not a ban for all customer contacts. Page-bounded tenant-filtered SQL, one extra read per nonempty page, existing PII authorization and pagination preserved. No new routes, tables, migrations or sending subsystem. Detail/mutation response shapes unchanged. Sender must still use per-contact current eligibility; empty list does not authorize sending. Added mandatory regression for current state, fresh grant, legacy/system negative exclusion, contact vs customer union and tenant isolation. Runtime NOT_EXECUTED.

## F1/F2 — profile edit contract

Customer detail/create/update now expose katoCode, status, rowVersion and primaryCategoryId. Contact detail/create/update expose status, rowVersion and primary. Existing names and PII redaction on commands remain; no additional permission or route. Person detail selects encrypted name and metadata in one tenant-scoped statement, decrypts only after existing CRM_PII_READ check; missing secret fails closed. Successful CAS returns its committed candidate version and category/primary metadata under the write lock; stale updates still fail. Archive/restore retain existing 204 and archived-detail restriction. Opt-out indicators remain in lists, not command results. Added mandatory named profile edit regression; runtime NOT_EXECUTED. No migration. 

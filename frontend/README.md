# RM React Foundation — non-live smoke candidate
Same repository, Java backend remains at root. Node 22.12+ and npm, JDK 21, Maven 3.9+.
Canonical package-lock.json recovered from successful CI artifact 16593439369; Maven frontend installation now requires it and executes npm ci.
```bash
mvn clean package -Pfrontend
java -jar target/rm-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev,frontend-smoke --server.address=127.0.0.1
```
Open http://localhost:8080/app/ (local example, not a compiled service URL).
```bash
cd frontend
npm test
npx playwright install chromium
RM_SMOKE_BASE_URL=http://localhost:8080 npm run smoke
```
For Vite hot reload: run backend separately, then `cd frontend && npm run dev` and open its printed URL. Only the existing public health GET is proxied. No arbitrary cross-origin credentials or native login. 
The optional Maven profile packages frontend/dist into BOOT-INF/classes/static/app. Default Maven build has no Node dependency. Smoke security admits static GET/HEAD only in explicit frontend-smoke profile, never prod/production or strict deployment. Existing API security remains unchanged; no CORS relaxation is required. Use only local disposable dev/H2 data. Native authentication requires canonical HTTPS, real origin/CSRF and separate R8 qualification. No live mutation, role assignment, tenant selection or actual CRM data. Preview IDs are not IAM roles. Health path is relative to /app/, preserving configured external prefix; no discovery headers are consumed as navigation to another origin. Reverse proxy prefix E2E remains open.
Playwright suite tests actual JAR served at local loopback and deliberately rejects anonymous business GET and unsafe static requests. Run only against local smoke instance. Browser success, dependency lock, Maven compilation and packaged JAR verification remain OPEN until actual execution.

## Page engineering R4.1–R5.2
27 non-live React page renderers (IAM 5, CRM 10, Tasks 12), projected from reviewed control drafts. Remaining 196 are catalog placeholders. CRM customer filtering/pagination and Tasks list/board use explicitly synthetic display rows; other views compose read-only tables, details and isolated draft controls. Selectors, secrets, scoped fields and mutation buttons remain disabled. No browser storage or API request payloads; only existing health GET. Hash deep links validate workplace/page membership as preview navigation, not IAM authorization. Reload and back/forward require no backend routes beyond /app/. Tests authored; no integrated execution claimed.

## P0-0 — qualification candidate (2026-12-12)
35 preview definitions, including all 13 §21.2 P0-0 candidate view IDs. IAM native transport candidate in src/api/nativeIam.ts is **not imported by the running UI**; no new network operations enabled. It requires HTTPS and /app/ prefix, uses fixed operation paths and same-origin cookies, fresh CSRF per mutation, validates response shapes, serializes mutations per instance, does not automatically retry unknown outcomes. A session coordinator and real browser qualification are still required before activation; no role granted from preview. Run npm test for model/transport fixture tests. No real authentication evidence claimed.

## P0-0 R2/R3A — explicit local HTTPS qualification
The default build and Vite dev server retain the old non-live shell. The **qualification-only** build and exact initial hash `#iam-qualification` mount a separate login / tenant list / tenant switch / logout interface only on loopback HTTPS. No production or native feature flags are enabled by the repository.
```bash
VITE_RM_NATIVE_QUALIFICATION=true mvn clean package -Pfrontend
```
Run the packaged JAR with existing `dev,frontend-smoke` profiles, bind loopback, provide a trusted local TLS keystore and configure canonical `RM_URL_SCHEME=https`, `RM_HOSTNAME=localhost`, `RM_URL_PORT=8443`, `SERVER_PORT=8443`, the existing native qualification property and disposable IAM/KMS keys. Example launch shape (operator-supplied TLS/keys remain required):
```bash
java -jar target/rm-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=dev,frontend-smoke --server.address=127.0.0.1 \
  --server.ssl.enabled=true --rm.security.native.qualification-enabled=true
```
Open the configured HTTPS origin with `/app/#iam-qualification`. Do not bypass certificate validation. Use disposable verified accounts with at least two active tenant memberships. Provide credentials only via local secret environment, never commit them. No fixture provisioning or TLS setup is automated by this package. Native UI E2E is opt-in: set `RM_RUN_NATIVE_IAM=true`, `RM_SMOKE_BASE_URL` to the configured local HTTPS origin, and `RM_TEST_IAM_EMAIL` / `RM_TEST_IAM_PASSWORD` in the test process environment; run `npm run smoke -- native-iam-qualification.spec.mjs --workers=1` from frontend. No trace/video/screenshots for this test. Existing non-live smoke suite is separate.
Session context is memory-only, revalidated against the real tenant list before and after selection. Reload clears the client selection. Logout immediately clears context; failed/unknown logout is not a success. Epoch invalidation prevents obsolete read/command responses from restoring a context; read requests are abortable, mutations are serialized per instance and never auto-retried. Cross-tab/browser reload mutation coordination, tenant data cache integration, tenant creation UI, registration/recovery and privileged operations remain OPEN. No claim of actual HTTPS/JAR/browser acceptance.

## P0-0 R3B–R3C — enterprise creation candidate
Qualification-only UI submits existing native IAM POST me/tenants with one cryptographically generated UUID per attempted command. The coordinator re-reads membership before submitting, distinguishes first/additional based on the list as a UI hint only, and re-reads after the command. Unknown outcomes are reconciled by exact UUID, display name and OWNER membership (and organization ID if returned). This is evidence of visible membership, not a proof of all submitted attributes. Absence is inconclusive; create/select remain blocked until positive reconciliation or local session teardown. No automatic or manual POST replay; no new UUID while unresolved within a mounted session. No persistent journal across reload/logout and no cross-tab guarantee. Operator must resolve ambiguous outcomes before creating another enterprise. Full React, integrated JAR, actual TLS/browser and independent BSR remain open.

## P0-0 R4A–R4C — identity lifecycle candidate
IAM-P02/P03/P04 in the explicit loopback HTTPS qualification UI. Confirm anonymous status via tenant-list 401 before using identity forms. Each command rechecks status, gets fresh CSRF and uses existing exact paths. 202 is generic request acceptance, not evidence of delivery or account existence. 204 is confirmation of that command, not login. Proof and password are supplied manually from the disposable qualification channel, never included in URL/storage or logged by the frontend. No automatic retry. Cross-tab races remain unqualified (preflight does not replace server authority). Actual email delivery/outbox, proof expiry/reuse, session revocation on reset and React/JAR/HTTPS E2E remain OPEN. 

## P0-0 R5A — versioned invitation and member registry candidate
IAM-P11 lists recipient-owned versioned invitations; acceptance re-reads exact invitation ID, tenant, recipient, generation and rowVersion before POST and confirms tenant membership afterwards. ORG-P08 issues a versioned invitation for a supplied verified fixture user UUID in selected tenant. ORG-P06 is an additional paged member metadata view; no global user discovery or personnel PII. Owner permissions are enforced by backend, not UI role labels. Invalidation clears all admin state; no auto retry or implicit tenant selection after acceptance. Unknown command results require server re-read/operator review. Recipient share-code/redeem, cancellation, names, real mail, complete selectors, cross-tab revocation and actual HTTP qualification remain OPEN.

## P0-0 R5B–R5C — functional RBAC candidate
ORG-P10/P11/P12: role list/create/activation, grant/revoke, employee assignment/revocation and separate owner working-role command, own and employee effective access. Human permission selection is sourced from DomainPermission at the parent SHA, excluding TENANT_RBAC_MANAGE and EVT_WORKER_DISCOVER; no gate opened. No role rename API exists in inspected controller. Member picker uses server page of metadata, no arbitrary UUID for role assignment. Role and assignment lists use existing unpaged endpoints; large-directory scalability remains open. All commands share coordinator barrier, fresh CSRF including PUT/DELETE and read-after-write checks; no optimistic grants. Separate requests are not an atomic authorization snapshot; server remains final authority and revocation/cross-tab runtime qualification remains open. R5A fixture and React build PASS on parent only. R5B/C tests authored; no fresh execution claim.

## P0-0 R5A.5 / R5D — share code and warehouse scope candidate
Recipient supplies trusted tenant UUID from owner, issues server token (10-minute server TTL), shares out of band, may revoke. Owner redeems in selected tenant; invitation is accepted separately by existing versioned flow. Token kept only in current memory/DOM, cleared on session commands, invalidation and expiry; hiding is not revocation. No token URL/log or persistent journal. Existing UUID invitation remains qualification fallback. Warehouse selector reads existing ORG locations with type WAREHOUSE; requires ORGANIZATION_LOCATION_READ separately from TENANT_RBAC_MANAGE. ORG-P14 uses real paged staff/member scope rows, active warehouse/member check for assignment, read-after-write pair verification; no permission inference from scope. Revocation of an absent pair may be a valid server no-op but is not claimed as observed revoked state. Existing inactive warehouses visible for revocation. Real cross-tenant, concurrency, revocation, browser and mail qualification remain open. No new server APIs or permission changes.

## R6A candidate
Canonical lock from R5D successful run; dedicated integrated JAR/PG17/HTTPS desktop browser job added. Disposable test-only account preparation is not a registration UI test. Real CA trust required, no ignoreHTTPSErrors; no browser traces/videos/screenshots. Runtime acceptance requires new exact-SHA logs. See docs/reviews/RM-FE-P0-0-RUNTIME-R6A.md.

## Parallel P0 development (2026-12-12)
IAM residual release qualification runs in parallel with native CRM and Tasks candidates. Existing loopback HTTPS flag and all server admission gates unchanged. BusinessPanel uses same SessionCoordinator barrier and same-origin native API. CRM-P01 paged/filter list, CRM-P03 company create/update, partial CRM-P04 company card; PERSON names not exposed. TSK-P01 list, TSK-P03 self task only with existing own profile and effective permissions, TSK-P04 detail, TSK-P05 assignee state moves. TaskTitlePolicy closed vocabulary, version/requestKey, read-after-write; unknown outcome memory-only write fence, no automatic retry. Profile not provisioned = read-only; KATO selector, contacts, direct-report selector, follow-up, other transitions and runtime tests remain open. Native endpoints have historical NEEDS_REWORK findings; implementation is not closure. No general application shell admission, no production use.

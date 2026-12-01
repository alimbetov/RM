# RM-HTTP-FC-01-FINAL-Q — native IAM v1 functional qualification and route freeze

## Evidence baseline

Exact SHA `3d2536eb27f224224cadca3c0fe0e514032105f9`: 38/38 visible checks, 23/23 completed workflows successful, development-admission and exact-sha-manifest PASS. H2 1372 reported / 491 skipped / 0 failures / 0 errors (881 executed). PostgreSQL 1372 / 26 skipped / 0 failures / 0 errors (1346 executed). IamNativeHttpQualificationTest 7/7 in both; Tcrud04VerifiedEntrypointQualificationTest 7/7 and validation architecture 1/1 in both. CI recovery closed on this SHA. New changes in this increment are NOT_RUN.

## Freeze boundary

13 native controllers, 69 method/path/handler contracts (65 IAM + 4 task recovery). Static comparison against RmNativeHttpSecurity found no missing or extra IAM allowlist entries. Canonical checked-in route inventory: src/test/resources/contracts/iam-native-v1.routes. MVC qualification compares registered handler methods exactly and checks unauthenticated GET and unsafe no-CSRF rejection. New changes to inventory require explicit review; do not silently remove compatibility endpoints or relax security. This is a route freeze, not a complete OpenAPI schema/DTO or production freeze. All native controllers remain qualification-only. No new business requirements, endpoints, migrations or dependency changes.

## User process sufficiency review (UP-01..05, source and existing evidence)

| Step | Existing route/contract | Assessment |
|---|---|---|
| UP-01.S01–02 | auth/registrations, registrations/verify | SOURCE; registration service tests, native login fixture; actual mail delivery and full HTTP proof journey open |
| UP-01.S03 | existing external OIDC path; native auth/login | native login PASS; OIDC admission separately governed |
| UP-01.S04–05 | me/profile, email-verification, email-change-requests/confirmations | source; profile strict JSON MVC PASS; email lifecycle service qualification, full HTTP change journey open |
| UP-01.S06 | auth/password-reset-requests/confirmations, me/password/change, sessions | source; password reset HTTP journey and account deletion/retention decision open |
| UP-02.S01–02 | native session, me/tenants, readiness/prepare | PASS native onboarding and KMS |
| UP-02.S03 | me/tenants, select | source and basic read; organization settings complete in FC-02 |
| UP-02.S04–06 | location/KATO, currency; dependent inventory/sales | organization/XD scope, not IAM closure |
| UP-03.S01–03 | invitation-code, redeem-code, invitations/accept, me/invitations | main native flow PASS; new rotation/revoke/expiry/foreign tenant test NOT_RUN; full concurrent redemption and cancellation of already-created invitation open |
| UP-03.S04–05 | roles, warehouse scope, me/access, me/roles, member effective-access | grant/revoke, warehouse and ownership MVC PASS; exact effective access is a snapshot, not command authorization |
| UP-03.S06 | issue/revoke/replace code, one-time redeem | new negative tests NOT_RUN; no pre-registration invite; cancellation of accepted/redeemed membership is not code revocation |
| UP-04.S01–03 | members/search, personnel, member details, suspend/restore | main scenarios PASS; populated privacy and personnel duplicate/concurrency/erasure qualification incomplete |
| UP-04.S04–06 | responsibility/tasks, CRM existing responsible endpoints | native task recovery PASS, service fixture for start/complete; CRM/QR recovery and LEFT/remove/rejoin decision open |
| UP-05.S01–04 | ownership-transfer reads, request, accept/cancel | primary multi-account transfer PASS; cancellation/expiry/concurrent HTTP variants incomplete |
| UP-05.S05–06 | tenant suspend/restore, management-audit, platform recovery service | audit and ownership source; full lifecycle HTTP and external break-glass/last-owner scenarios not all HTTP-qualified |

## Remaining gates

1. Native core route freeze qualified only after this SHA's new tests and both admission gates pass.
2. Full IAM behavioral/DTO freeze remains HOLD: complete native registration/reset/email lifecycle, invite concurrency and post-redemption cancellation contract, personnel uniqueness/retention/rotation and independent tenant concurrency, ownership negative matrix.
3. Cross-domain responsibility CRM/QR and full task execution HTTP remain FC-04; organization profile/readiness beyond native route and first CRM customer remain FC-02/03.
4. Unregistered invitation, LEFT/remove/rejoin and deletion/retention require explicit normative decision; no silent implementation.
5. Full OpenAPI schemas, status/validation contracts and 59 mandatory scenario coverage remain FC-05; external mail, reverse proxy, production IAM privileged authentication remain HOLD.

## Verdict

Native IAM main management paths have qualified evidence at the reviewed baseline. No claim that all user process variants or production controls are closed. Preserve compatibility and progress to FC-02 only following agreed scope and current exact-SHA qualification. Catalog and production HOLD.

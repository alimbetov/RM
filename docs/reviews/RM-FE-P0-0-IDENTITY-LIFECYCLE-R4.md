# RM-FE-P0-0 R4A–R4C — native identity lifecycle candidate
Parent a566d1094b79070891331c4a909ff154e2f128a2; §21.2–21.3 of RM-FE-BPA-R4-DESIGN-TZ-v1.0 remains authoritative. Existing IAM-P02/P03/P04, no new view IDs. IAM-P06 form annotated. No change to production shell, backend, CORS, profile or feature gates.
| View | Owner contract (POST relative to /api/v1/iam) | Status |
|---|---|---|
| IAM-P02 | IamAuthController /auth/registrations (email, 202) | INTEGRATED_NOT_QUALIFIED |
| IAM-P03 | /auth/registrations/verify (challengeId, proof, password, 204) | INTEGRATED_NOT_QUALIFIED |
| IAM-P04 | /auth/password-reset-requests (email, 202); /auth/password-reset-confirmations (challengeId, proof, password, 204) | INTEGRATED_NOT_QUALIFIED |
Owner: NativeAuthHttpAdmission / EmailIdentityService; verified Java DTO constraints; same-origin fresh CSRF; shared coordinator mutation barrier; anonymous preflight; generic accepted result; no implicit login or tenant access. No secret URL, state snapshot, storage or response logging. Manual proof entry is a qualification choice, not production mail delivery UX. No auto retry. R3 unknown outcome remains memory-only; R3-RQ pending at parent (23 queued, 1 in progress at inspection). Authored 3 transport and 3 coordinator fixtures; actual execution and full build not established here. Negative real HTTP tests, expiry/reuse, reset revocation, email delivery, cross-tab behavior, accessibility/localization, R5/R6 remain OPEN. Production HOLD; no canonical FAS promotion.

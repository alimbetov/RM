# RM repository instructions

## Mandatory API change checklist — all development, GAZ and FAS

Whenever an HTTP API is added, changed or removed, review and reconcile its security configuration in the same change package, before committing. This applies to GET/read-only APIs as well as mutations.

- Inspect the actual controller method/path and the applicable Spring Security filter chain. For Native APIs, review and update `src/main/java/kz/rm/iam/RmNativeHttpSecurity.java` explicit method/path allowlist as required. Remove stale registrations for removed routes. Preserve deny-by-default, authentication, Origin/CSRF controls and current domain RBAC/tenant/object authorization; do not introduce permissive wildcards or bypasses.
- Reconcile controller mappings, explicit security admission, frozen route inventory (`src/test/resources/contracts/native-v1.routes` for Native APIs), reviewed OpenAPI, DTOs and affected route/admission counters. Verify exact method/path/admission parity, uniqueness and absence of unintended routes before push.
- Verify an authorized positive request and applicable negative cases (anonymous/invalid session, wrong Origin, missing CSRF for unsafe methods, denied permission, foreign tenant/object and revoked grants). Reuse existing qualification tests where possible. Require actual applicable CI evidence before claiming AUDITED or release readiness.
- Record the security review and affected evidence in the package report. If a security configuration change is unnecessary, record the reason; a new controller alone is not a complete API implementation.

Regression lesson: FX recovery GETs at 407d1757 were omitted from the explicit Native allowlist and failed with 403 and route parity violations. Repair 23024762 registered the two authenticated GETs without weakening security. Prevent recurrence through the checklist above.

## Mandatory public URL standard — all future development, GAZ and FAS

Read [RM-URL-STANDARD-R1](docs/spec/RM-PUBLIC-URL-DEPLOYMENT.md) before any API, file, business-link, notification/QR, frontend, configuration or HTTP test change. This is an owner-approved normative extension of RM-PLATFORM-STANDARD-R2, not an optional refactor.

- Use rm.url / RM_HOSTNAME and the existing URL resolvers for every own absolute public URL. Share relevant route constants across controllers/security/resolvers. Do not introduce hardcoded RM hostnames, request-derived public origins, duplicate URL builders or persisted deployment-dependent business links. External issuer/storage/integration endpoints remain independent.
- New or changed operations must reconcile registered method/path, security, frozen inventory and OpenAPI, and include applicable canonical origin, alternate hostname, encoding, link target authorization and file/transport tests. Relative MockMvc route tests remain valid; absolute RM URLs and allowed browser Origin in integration tests use canonical configuration. Preserve deliberately hostile fixtures and existing tests.
- Record URL compliance and applicable evidence in each package report; mark N/A with reason. Fix confirmed deviations or record open P0 blockers. Do not close FAS or Exact-SHA without actual evidence. Batch development without waiting for CI is permitted when owner requests it, but does not waive qualification or release gates.
- Keep the implementation status distinct from this normative requirement; unresolved FINAL-Q coverage and architecture enforcement are still open. Do not turn on deployment or feature flags by adopting the standard.

## FAS audit tasks only

For `FAS! ALL`, `FAS! <module>`, and any FAS audit/remediation task, first read:

- [RM-FAS-ALL-R1](docs/spec/RM-FAS-ALL-R1.md), especially RM-FAS-FINAL closure mode.
- [RM-FRONTEND-API-BUSINESS-AUDIT-R1](docs/spec/RM-FRONTEND-API-BUSINESS-AUDIT-R1.md).
- [Canonical FAS audit register](docs/reviews/RM-FAS-AUDIT-REGISTER.md).

Do not expand the approved MVP. Fix known deficiencies and qualify existing business journeys. Record actually verified AUDITED operations/controllers immediately in the canonical register; produce a final report per module. Reuse applicable evidence and reopen only impacted scope. Maintain existing security and exact-SHA gates. Coordinate shared files with current HEAD and non-force expected-SHA writes. This instruction does not authorize new product scope, deployment, or background execution.

## RM-FE-BPA-R1 shortcut

When the user sends `gaz` as a standalone command, execute the roadmap and saved prompt in [RM-FE-BPA-R1 §34](docs/spec/RM-FE-BPA-R1.md#34-дорожная-карта-и-команда-gaz) on `base_dev`. Read the live roadmap before choosing work. Resume the first eligible `gaz in process` step or start the first eligible unmarked step. Review the preceding stage and the dependencies of the selected package before implementation, including applicable `gaz done` outputs. Fix confirmed omissions or defects and reopen impacted qualification when required. Implement and commit related changes in packages. Run applicable tests at the end of each package and persist the review findings, fixes, test evidence and step status in the roadmap. Apply the FAS instructions above to work covered by FAS. Existing release and exact-SHA gates apply.

## PostgreSQL performance rollout
For owner-approved PG optimization tasks, apply [RM-PG-PERFORMANCE-STANDARD-R1](docs/spec/RM-PG-PERFORMANCE-STANDARD-R1.md). Reuse the Radar pilot pattern, do not repeat partition-count/JIT research per module. Keep existing physical layout by default, preserve existing business and security invariants, no blanket repartition or production activation. Use applicable existing test/FAS/exact-SHA gates and record actual evidence; no MVP expansion.

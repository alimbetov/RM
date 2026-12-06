# RM repository instructions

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

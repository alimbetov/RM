# RM-GAZ-MVP-BSR-FINAL-R1B/R1C — technical audit and residual qualification

Source baseline 1aeeb05f0202d9b8b10ebc3006f0fc9556438753; previously executed evidence SHA cc2ca7f75cd824f5395ada46c1049a7808ba727e. R1A successor CI observed incomplete. No cross-SHA acceptance, no canonical BSR/FAS promotion.

## Findings
### CORE-IAM-01
Independent SQL footprint and no implicit roles already asserted in signed fixture; concurrent first-tenant test previously counted workspaces/events only.
Residual / candidate: Strengthened existing concurrency test: random legal name, winning org+owner footprint, losing key no config/capture/event/grant. Actual server restart still open.

### CORE-IAM-02
Signed invalid token/foreign/unverified/suspended tests and direct zero footprint.
Residual / candidate: Verify denied target and native boundary variants; no final admission.

### CORE-IAM-03
Native recipient-code lifecycle and explicit grants, foreign reads denied; separate role matrix A/B/AB.
Residual / candidate: Combine signed enrollment, business command and independent owner deltas.

### CORE-IAM-04
Existing explicit role revocation and membership suspension races.
Residual / candidate: Audit both-order global account versus confirm variants and actual lock edge.

### CORE-IAM-05
Existing buyer suspension/deletion checkout and confirm plus retained identity evidence methods.
Residual / candidate: Verify actual concurrent read after account deletion/suspension and preservation of allowed immutable history.

### CORE-IAM-06
Existing handover both-order scope tests and browser revoked staff/picker markers.
Residual / candidate: Qualify strict object scope A/B/AB and pick both-order under signed authority.

### CORE-ORG-01
Native organization lifecycle/currency policy and service lifecycle/stock guard tests exist.
Residual / candidate: Browser location creation currently direct HTTP, not full UI lifecycle; complete negative cases.

### CORE-ORG-02
Six receipt/transfer/confirm/deactivation schedules already mapped; close/reactivate tests exist.
Residual / candidate: Close vs receipt/transfer/confirm residual and observed PG lock edges; reconcile INACTIVE retains legitimate stock.

### CORE-CRM-01
crmSfcPersonContactInteractionContractJourney body confirms same-name person independence, foreign contact denied, encrypted person name, tenant lists; existing company journey mapped.
Residual / candidate: Verify all COMPANY duplicate/contact variants and explicit signed actor/UI.

### CORE-CRM-02
Existing person/company CAS, contact CAS, bounded search; encrypted payload and tenant scopes.
Residual / candidate: Review deterministic signed contact race and durable SQL oracle.

### CORE-CRM-03
Existing archive/checkout both-order methods mapped; contract activation/archive pair exists.
Residual / candidate: Verify exact archived CRM linkage policy and retained order hash.

### CORE-CRM-04
Lifecycle/replay/terminal race and suspended/foreign assignee evidence already mapped.
Residual / candidate: Signed variant and actual lock-edge evidence.

### CORE-CRM-05
crmSfcOrderHistoryRequiresBothGrantsAndExplicitCustomerLink body: CRM-only denied, both allowed, SALES-only denied, same-name unlinked empty, explicit consent history.
Residual / candidate: Unverified matching email and native UI read path still require review.

### CORE-CRM-06
Both concurrent history/revoke and history/dispute methods exist (helpers need full review); account deletion retention methods exist.
Residual / candidate: Review delete × history both orders and allowed retention.

### BSR-TASK-01
Existing 58-test Task suite includes lifecycle/reschedule/followup and denied actors; older CRM fixture inserts synthetic SQL.
Residual / candidate: Added signed real CRM company/interaction → linked task → start/reschedule/complete, direct event actor/order, foreign/closed source zero new writes.

### BSR-TASK-02
Older t33/t35/t38/t52 use direct SQL source status; t38 start latch did not prove PostgreSQL block; actual CRM cancellation T00 events covered separately.
Residual / candidate: Added signed real cancellation vs followup both commit orders, pg_blocking_pids, actual CRM event and task/links, sealed snapshot/replay and explicit reconciliation. Separate cancellation × complete/assign both-orders and process restart remain open.

## Candidate implementation
- R4FirstTenantOnboardingQualificationTest: strengthen existing independent concurrent loser/winner footprint, no new method.
- TaskServiceQualificationTest: two new methods bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources and bsrTask02RealCancellationAndFollowupBothCommitOrdersPg; real CRM authenticated commands, local synthetic signed issuer, distinct actor identities, actual PG blocker relationship, canonical event/actor and snapshot/replay oracles. Old SQL-fixture tests retained. Target Task service 60 methods (58+2); PG canonical test executions target +2 subject to actual runner inventory. No production code, DB migration, workflow or service mapping changes. H2 skips PG-only case by design; PostgreSQL must execute both. Candidate not run locally. Exact SHA CI required.
## Admission
R1B/R1C technical inventory 16/16 reviewed at varying depth, not full method-body acceptance. 0/59 fully accepted, FAS106 unchanged, business/production HOLD. Frontend push workflow path filtering explains 25 vs 26 for docs-only successor; no fresh frontend evidence inferred. Required browser qualification must execute at frozen candidate when applicable.

# RPT.07-Q / EVT.05B-Q — Candidate qualification

Baseline: `55ae7234bdb4f0d0c71bfe9484d6cc30b45273d5` (27/27 push workflows successful; management HTTP admission denied).
Candidate-only opt-in; production and active contract remain HOLD. No delivery, activation or scheduler admission.

| Operation (relative to /api/v1/tenants/{tenantId}) | Candidate assertion | FAS status |
|---|---|---|
| `GET /reports/templates` | RM-R02, no-store | PENDING_ACTUAL_EXACT_SHA |
| `GET /reports/jobs` | Owner instance | PENDING_ACTUAL_EXACT_SHA |
| `POST /reports/jobs` | REGISTERED; replay | PENDING_ACTUAL_EXACT_SHA |
| `GET /reports/jobs/{instanceId}` | NOT_CLAIMED | PENDING_ACTUAL_EXACT_SHA |
| `POST /reports/jobs/{instanceId}/retry` | RETRY_PENDING after expiry | PENDING_ACTUAL_EXACT_SHA |
| `GET /evt/policies` | Empty and populated | PENDING_ACTUAL_EXACT_SHA |
| `POST /evt/policies` | 201 DRAFT | PENDING_ACTUAL_EXACT_SHA |
| `GET /evt/policies/catalog` | Catalog array | PENDING_ACTUAL_EXACT_SHA |
| `GET /evt/policies/{ruleId}` | Current revision | PENDING_ACTUAL_EXACT_SHA |
| `PUT /evt/policies/{ruleId}` | Revision 2; stale conflict | PENDING_ACTUAL_EXACT_SHA |
| `GET /evt/policies/{ruleId}/history` | Three events | PENDING_ACTUAL_EXACT_SHA |
| `PUT /evt/policies/{ruleId}/state` | PAUSED | PENDING_ACTUAL_EXACT_SHA |
| `POST /evt/policies/{ruleId}/preview` | Pinned owner source, read-only | PENDING_ACTUAL_EXACT_SHA |

Required evidence: NativeReportManagementHttpQualificationTest.candidateReportManagementHttpLifecyclePg, AuthorizedPlacedPreviewQualificationTest.candidatePolicyManagementHttpLifecyclePg, PostgreSQL, no skipped tests, exact SHA XML digests and artifact provenance. Active contract remains unchanged. Canonical FAS acceptance requires subsequent per-operation artifact review, URL/TLS and business coverage; source or workflow success alone is insufficient.

## Q2 evidence hardening
The candidate gate requires all three flags for controller registration and security admission. Reporting-only tests deny all eight EVT routes. Both management journeys additionally verify missing CSRF and foreign Origin. The EVT PostgreSQL workflow requires 13 unique operation markers attached to the corresponding successful testcase and records method, path, testcase, scope and SHA-bound XML digests. Markers do not imply real network/TLS or production admission. Actual evidence and canonical FAS acceptance remain pending.

CI regression at `5814b0e7d38cb257a35212d45d43b6db5e2e7565`: workflow inventory drift for rm-evt-ie06-preview.yml; impact-shadow job 147463822400 failed with INVENTORY_INVALID. Reconcile the changed workflow blob only; retain advisory-only and EXECUTE_REQUIRED policy.

## RPT.08 / EVT.06 candidate increment
At e5488276c6dc95aa37d59500f856898beed86c13, RustFS job 147465590641 failed resolving Maven Central maven-jar-plugin 3.5.1 (HTTP 429); no business-code workaround. EVT runs 48062925238 and 48064277631 had no jobs: duplicate workflow sections caused by replacement-string corruption. Rebuilt from the previous workflow, extracted fail-closed per-operation validator with unit tests. RPT.08A checks completed job over HTTP, follows canonical enclosure, compares bytes and parses XLSX. EVT.06A adds cross-tenant canonical-event rejection. RPT.08B/EVT.06B extend disposable CI TLS discovery and security on both hostname phases (four positive discovery routes; remaining nine live TLS positives pending). No production activation, no scheduler enablement, no FAS promotion without actual evidence.

## RPT.08B / EVT.06B — dual-host lifecycle expansion
Historical candidate SHA `5814b0e7d38cb257a35212d45d43b6db5e2e7565`: EVT workflow 48062469471, both jobs successful; preview job 147463825243, artifact 16167209402, provider digest sha256:b07f3cc72fea8508a0287b8d11e767f596f17358ad79b580dc0cdd700ba6dfbc. Metadata only; not reusable for this SHA. Domain PostgreSQL job 147465552838 at e5488276 failed resolving dependency-plugin 3.9.0 (Maven 429). Preserve the concurrent e01f404 verifier and XLSX checks; extend only runtime discovery and security.

The disposable CI runtime now requires nine positive operation IDs per hostname phase (two Reporting discovery and seven EVT lifecycle/catalog), all thirteen foreign-session and foreign-tenant denials, anonymous GET rejection, CSRF and Origin denial on writes, revision conflict, RBAC revocation/restoration and immutable persisted PAUSED policy/history across restart. Positive TLS registration, job detail, retry and EVT preview remain unqualified until real calendar/worker/canonical-event fixtures exist. Candidate only; all FAS statuses remain pending. No production activation or direct database manipulation.

## RPT.08C / EVT.06C candidate runtime closure
Observed SHA 5d4f1680b7d4e2f05789d91ae19b7f3d98701477: EVT run 48065204961 job 147473334604 PASS, 72/72, 13/13 operation markers; artifact 16170910662 digest sha256:5f49db5135982783e257d6a451a18df0da8ccf0cf8c59d3ccb611c6ecbdcfa73. RustFS run 48065204971 job 147473341816 PASS, 9 positive and 13 negative operations on both hostnames; artifact 16171540705 digest sha256:cda954457182c3a154c2bebe8cb42e5c5e3583fb470bd23d143475f9e554d366. Logs and metadata inspected, archive contents not independently downloaded. New fixture seeds calendar, actual checkout event, and two failed worker attempts via owner service and signed worker. Candidate TLS registers, discovers and retries real jobs and previews the canonical event. Between hostnames, explicit test worker executes first-phase registered and retried jobs with real RustFS/ClamAV; second hostname verifies publication, canonical enclosure, XLSX bytes and completed retry denial. Second-phase jobs remain for separate recovery qualification. All new evidence pending actual exact SHA. No production admission or canonical FAS promotion.

## RPT.08D.3 / EVT.06D.2 — accepted exact-SHA candidate qualification

Execution SHA `664ee59326b87789a4e1c7c7b2ad13c625b4ee9d`. [PG 48070156946 / 147490534610 attempt 1](https://github.com/alimbetov/RM/actions/runs/48070156946/job/147490534610) and [TLS 48070156089 / 147490531084 attempt 1](https://github.com/alimbetov/RM/actions/runs/48070156089/job/147490531084) both completed successfully. [PG 16172167516](https://github.com/alimbetov/RM/actions/runs/48070156946/artifacts/16172167516) SHA-256 `a8a700c8f2b65a89b9a8180d5b37908ed0d76982ff01ed0c9395142c5034fd56`; [TLS 16170828701](https://github.com/alimbetov/RM/actions/runs/48070156089/artifacts/16170828701) SHA-256 `dbf6434118cf5b28ab2e32af26f54b59d3493ca464cb8a81b3748c298c3c5b58` (independently verified). Independently downloaded and checked ZIP CRC/SHA-256, exact SHA/run/attempt, 6 XML digests and original testcase stdout markers; 104/104 passed (72 EVT PostgreSQL, 30 pure, 2 Reporting), 0 skipped, failed, errored or flaky/rerun testcases. Runtime JSON matches console reports and console digest; 13/13 positive and 13/13 negative operations in both TLS phases. Actual signed test worker publishes first-phase registered and retried jobs via PostgreSQL/RustFS/ClamAV, second phase verifies COMPLETED, canonical Link, binary size/hash, XLSX package and denied completed retry. Upgrade 2/2: [job 147490534318](https://github.com/alimbetov/RM/actions/runs/48070156946/job/147490534318), [artifact 16172765366](https://github.com/alimbetov/RM/actions/runs/48070156946/artifacts/16172765366) SHA-256 `ddc1057c097232142b3f6a8d192858c7c3aecdb00f8ef4a1bc29a3632d17204c`, verified ZIP and both XML digests. JAR digest manifest matched, binary JAR not independently available.

| Operation ID | Method and path | Exact-SHA disposition |
|---|---|---|
| rmReportTemplates | `GET /api/v1/tenants/{tenantId}/reports/templates` | AUDITED — staged candidate |
| rmReportJobs | `GET /api/v1/tenants/{tenantId}/reports/jobs` | AUDITED — staged candidate |
| rmReportJobRegister | `POST /api/v1/tenants/{tenantId}/reports/jobs` | AUDITED — staged candidate |
| rmReportJobDetail | `GET /api/v1/tenants/{tenantId}/reports/jobs/{instanceId}` | AUDITED — staged candidate |
| rmReportJobRetry | `POST /api/v1/tenants/{tenantId}/reports/jobs/{instanceId}/retry` | AUDITED — staged candidate |
| rmEvtPolicyList | `GET /api/v1/tenants/{tenantId}/evt/policies` | AUDITED — staged candidate |
| rmEvtPolicyCreate | `POST /api/v1/tenants/{tenantId}/evt/policies` | AUDITED — staged candidate |
| rmEvtPolicyCatalog | `GET /api/v1/tenants/{tenantId}/evt/policies/catalog` | AUDITED — staged candidate |
| rmEvtPolicyGet | `GET /api/v1/tenants/{tenantId}/evt/policies/{ruleId}` | AUDITED — staged candidate |
| rmEvtPolicyRevise | `PUT /api/v1/tenants/{tenantId}/evt/policies/{ruleId}` | AUDITED — staged candidate |
| rmEvtPolicyHistory | `GET /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/history` | AUDITED — staged candidate |
| rmEvtPolicyTransition | `PUT /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/state` | AUDITED — staged candidate |
| rmEvtPolicyPreview | `POST /api/v1/tenants/{tenantId}/evt/policies/{ruleId}/preview` | AUDITED — staged candidate |

Reporting management 5/5, EVT management 8/8; two candidate controllers closed in canonical register only. All 13 entries match staged OpenAPI and do not overlap the frozen active route inventory. Prior PENDING table is historical; this acceptance supersedes it for the specified SHA. At observation 20/27 workflows successful, 7 in progress, no failed. No production activation, delivery/scheduler enablement, active OpenAPI changes or full Reporting/EVT module closure. Second-phase jobs not executed in this journey. Current release admission remains HOLD; documentation-only registration does not imply new-SHA CI success.

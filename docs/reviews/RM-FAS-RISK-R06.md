# RM-FAS-RISK-R06 — Historical Coverage Qualification

Issue #23; RM-FAS-FINAL; approved INT-03 (CR-MVP-INTELLIGENCE-EVT-01) only.
Reviewed source SHA: 42e9ffc63255b865632f069893fb719ee7780d46.
Candidate parent: f3bbdf1cebef830c30b2c41ed5344cdda75227f6. Six relevant runtime/test/schema blobs rechecked unchanged between these SHAs.

## R06.1C — authoritative coverage and revision fencing
Status: QUALIFICATION_PENDING. No operation or controller AUDITED by this increment.
IntelligenceController declares four qualification-only HTTP operations, including GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/abc-xyz. This increment is restricted to the historical coverage dependency of that operation, not full controller or module closure.

Source findings:
- AuthorizedAbcXyzService reads a bounded 12-week UTC observed fulfillment population from crm.int_l2_expected_source. It deliberately passes false for completeHistory, reports PARTIAL and leaves XYZ UNKNOWN. Preserve this guard.
- db.changelog-master.sql, 6802 onward: FULFILLED rows derive from unique COMPLETED events, accepted sales line prices, reservation and FULFILLMENT movements. An absent row is not a measured zero.
- MultidimensionalCoverageService independently reconciles owner/fact/receipt identities, L2 contributions, periods, cells and memberships using PostgreSQL repeatable-read. Current parity does not establish historical capture continuity.
- Existing source revision journal (changeset 0204) records transactional source inserts and uses snapshot cardinality rather than max identity to detect late commits. Do not introduce a second source revision mechanism.
- FulfillmentCoverageLifecycle is explicitly an internal candidate evaluator without persistence, trusted owner writer or production admission. Separate assortment revision is required. No qualified authority was established in reviewed components for continuous historic eligibility, capture interval, or stockout/censoring. Candidate zero completion cannot be admitted as demand.
- WarehouseHistoricalAnalytics reconstructs a bounded recorded on-hand ledger only with a verified baseline/chain. On-hand history alone does not establish historical available-to-order stock, assortment eligibility or latent demand.

Residual blocker R06-HIST-AUTH: identify and qualify owner-side historical population and continuous capture authority, stockout/censoring semantics and snapshot/revision fences before integration. This is a qualification blocker, not a confirmed regression in the conservative current behavior. No new schema, source writer, runtime feature, REST, metric or method policy introduced.

## Candidate tests
Extend existing AbcXyzClassifierTest.historicalCoverageLifecycleRejectsGapsStaleAndForeignEvidence (already listed in rm-intelligence-targeted.json) for foreign warehouse, currency, window, mixed capture epoch, explicit population mismatch and short capture; all rejected assessments must have empty units. Existing successful candidate, missing weeks, stale source/assortment and foreign tenant checks retained.
No tests executed in this turn. No run/job/attempt/artifact digest claimed for candidate.

## Evidence and gates
At reviewed source SHA 42e9ffc63255b865632f069893fb719ee7780d46 observed 24/24 push workflows successful, including A1 schema run 47294028285, Exact-SHA admission run 47294028266, Development Admission run 47294028389. Workflow-level status only, not method-level artifact evidence or current candidate admission.
Targeted diagnostic workflow, independent PostgreSQL persisted owner oracle, native HTTP scope/error/OpenAPI tests and RM-R08 binding evidence still require execution and admission. Reporting and Scheduler remain open; no change to their register rows. Production HOLD; no gate changes.

## Next
Qualify the Catalog/Inventory/Sales owner contracts for historical eligibility, continuity and stockout/censoring; require independent authority for assortment revisions and persisted capture evidence in a consistent snapshot. If history cannot be established for a period, retain UNKNOWN rather than manufacturing zero history. Then qualify existing HTTP and RM-R08 diagnostic journey on persisted facts independently of full-history admission.

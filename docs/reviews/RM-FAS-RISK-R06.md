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


## R06.1D — population authority and availability
Reviewed db163ab9073723d688f6c5ca0747578f847f7966; candidate parent d485c93b69ab1d579aa00c4032994aa73c143efe. Owner service, test, report and schema blobs rechecked unchanged; shared register merged from new HEAD. Source review only for owner authority.
- D.1 Catalog publish/archive writes cat_item_event with prior/new version and occurred_at; immutable catalog events/prices and versioned group assignments are useful owner sources. Tenant publication alone does not prove warehouse/currency eligibility or historical completeness.
- D.2 InventoryReservationService updates reserved and writes RESERVED/RELEASED/FULFILLED events. Reservation events are immutable. WarehouseReservationAnalytics reads live availability; WarehouseHistoricalAnalytics proves bounded recorded on-hand only. Historical reservation baseline, completeness and ordering with movements remain unqualified.
- D.3 SalesIntelligenceReadPort uses whole-history unique event cardinality before period selection. This is not proof of uninterrupted capture or latent demand.
- D.4 Existing source fence is insufficient for historical availability: 0204b trigger allowlist omits Catalog and reservation events; int_dim_reservation_revision ignores state-only updates including release. Correct for contribution scope, insufficient as sole historical availability fence. Preserve completeHistory=false; need independently qualified population and availability revision evidence in one snapshot.
- D.5 Extend existing AbcXyzPostgresOracleTest.absentObservationIsNotNumericZero with synthetic independent PostgreSQL counterexample: identical zero fulfillment over 12 weeks and identical on-hand, distinct reserved quantities and unavailable-week counts. Classifier gate with positive mean remains UNKNOWN. Not real owner continuity or concurrency proof. Candidate execution pending.
- D.Q Historical exact SHA b1e926ce12d61f5afc3f45e30cbca8983e43abbf: targeted run 47304910243 job 144945333233, 116 tests, 0 failures/errors/skips; classifier 4, PG oracle 2, report binding 2. Exact JUnit verifier succeeded. Artifact 15826890825, GitHub reported SHA-256 64ef42c7690a1f37de939ff859228603b6166e87a51e080961abd1cb8b1ff940; archive not independently inspected. Diagnostic only. A1 run 47304910360 job 144945333666 failed Maven Central HTTP 429 dependency preflight; populated migration and preservation verification skipped. Source-schema job 144945334081 succeeded. Full admission cancelled on that SHA. No current GREEN claimed.
Residual R06-HIST-AUTH OPEN. No new runtime/schema/routes/gates. Next: qualify existing diagnostic native HTTP and owner-fact to RM-R08 path independently; establish owner history authority before enabling XYZ. No AUDITED promotion.

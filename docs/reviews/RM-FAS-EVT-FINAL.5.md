# RM-FAS-EVT-FINAL.5 — Cross-domain owner journey qualification

Source baseline c476369d8b3e013ae504269aec8138e5b09f136b. Approved existing EVT qualification-only scope; production HOLD. No new business capability, producer, routes, production Java, migration or scheduler activation.

| Track | Owner anchor / actual boundary | Evidence / residual |
|---|---|---|
| 5A Sales | SalesPlacedEventReadPort, CanonicalFactDeliveryService, EventDispatcher, EventMaterializer; PLACED schema 2 only for delivery | mixedOwnerCanonicalDiscoveryNeverCreatesUnadmittedEffectsPg; actual checkout/receive/confirm/cancel, canonical oracle, per-source receipt, digest/schema parity, other tenant untouched, one explicit materialization; CONFIRMED/CANCELLED/COMPLETED preview/evaluation only |
| 5B Inventory | InventoryEvtMovementReadPort, EvtProjectionRegistry, AuthorizedPlacedPreviewService; STOCK_MOVEMENT typed evaluation, both warehouse scopes | concurrentInventoryEvaluationPinsOwnerEvidenceWithoutDeliveryPg; two workers one pinned receipt, digest/schema SQL oracle, revoke either assignment denies replay, restore returns original receipt, no effect. Existing persistedInventoryRuleUsesOwnerProjectionAndCannotDeliverPg retained |
| 5C IAM | EvtPreviewAdmission, TenantAuthorization, 0294 generation fence, actual offboard/rehire/global account operations | FINAL.2–4 tests retained; actual execution pending; Sales historical visibility policy still open |
| 5D Scheduler | AnalyticalLifecycleScheduler/AnalyticalJobService own NIGHT/INTRADAY; no generic EVT temporal coordinator or admitted direct dispatch | source review, no invented scheduler event or runtime activation; separate scoped admission needed for direct Scheduler-to-EVT execution; do not classify as tested |
| 5E Reporting/Radar | ReportEventDiscovery, ReportInAppDispatch, PublishedReportAccess, NativeReportController; R02 XLSX only | reportDispatchRecoveryAndNativeBinaryPg includes actual publication, crash/replay, revoke/rehire, independent catalog/Radar. Historical accepted metadata routes at 3a2bc2bd do not qualify newer SHA |
| 5F Tasks/Radar | TaskService, TaskOverdueQueryService; manager-led recovery after Sales Inbox, not automated TASK notification | virtualShiftHandsOffAnOverdueTaskAfterNotificationRecipientLeavesPg retained; no admitted TASK-to-EVT producer, no fabricated deadline event |

## Findings and repair
EVT-FAS-XD-01: owner projections tested individually, mixed actual source stream lacked explicit receipt/disposition/no-auto-effect oracle. Add bounded mixed discovery case (manual qualification consumer sees all owner facts; signed worker remains PLACED-filtered).
EVT-FAS-XD-02: inventory evaluation tested sequential replay but not concurrent identical receipt plus both current warehouse assignments after persisted result. Add two-thread case. No production behavior changed.

## Admission
68/68 mandatory source methods listed in workflow. Prior FINAL.4 exact-SHA 18a4ededc97b1188f9d213561086591e7951c086: dedicated EVT run 47378163406 queued; Exact-SHA and Domain Security cancelled at observation. New compilation, PostgreSQL, XML and exact-SHA evidence pending. No AUDITED promotion. 5D is a scope boundary, not closed functional delivery; reconcile normative MVP deadlines before module closure. Next FINAL.6 actual route/owner journey inventory and contract admission.

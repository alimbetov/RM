# RM-FAS-EVT-FINAL.2 — Recipient lifecycle and generation fencing

Source review baseline ce90ded6c1169862739ce7fb2429ee4e29e499c7; rebased without EVT source/workflow drift onto 1df6297b4ea58c4d259713e9853e18a91f771708; earlier R05 evidence remains historical and scoped to 42e9ffc63255b865632f069893fb719ee7780d46. Existing approved EVT simulation/in-app qualification only; production HOLD. No new route, migration, transport or business feature.

## Findings and repair before admission
- EVT-FAS-01/02: current tests cover suspension, restoration, offboarding and rehire but did not independently exercise real irreversible GlobalAccountDeletionService against existing PENDING/LEASED delivery intent, or exact enqueue replay after recipient generation changed and old intent retired. Extend evidence rather than change the existing generation contract.
- Add three PG methods (simulationGlobalAccountDeletionBeforeClaimPg, simulationGlobalAccountDeletionBeforeCompletePg, simulationDeletedRecipientExpiredLeaseCannotBeReclaimedPg). Actual IAM delete + exact request replay, independent account status/version and deletion event count, DEAD/attempt/lease/no-notification oracle, denied new enqueue, expired lease cannot be reclaimed. Synthetic lease expiry only, not real-time SLA.
- Extend actual suspension/restoration and rehire methods with exact old event enqueue replay, immutable original generation and no revival; existing new-event success stays. Existing dedup contract returns old ID, not new delivery. No user-facing change.
- Dedicated EVT workflow now requires all 60 @Test methods in AuthorizedPlacedPreviewQualificationTest, one execution each, no skips/failures; other workflow guards remain.
- EVT-FAS-06: historical already-delivered Sales inbox list/ack uses current IAM grants, not delivery generation. This is distinct from pending delivery; normative rule for historical visibility after rehire not established here. Keep historical behavior and DDL unchanged pending contract reconciliation; no unapproved schema expansion.
- No direct EVT HTTP controller added; internal services must use applicable owner journeys, not fabricated routes.

## Admission
Source review and static manifest reconciliation only. Compilation, actual fresh/populated PostgreSQL, independent JVM and exact-SHA evidence pending. No AUDITED promotion or module closure. Prior observed run 47377198437 was queued at 6e059afc; it does not qualify this candidate. Next: verify new workflow jobs/XML, then crash/recovery and existing inbox owner journey qualification. Preserve canonical audit register, no production enablement.

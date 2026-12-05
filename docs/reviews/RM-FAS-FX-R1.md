# RM-FAS FX — FINAL checkpoint

Source baseline 5193793a05b54f26efa5b9e0b6e584d554be12af. Candidate commit containing this report. FE-FX-001 existing recovery repair, plus FE-FX-002 typed governance conflicts. No new routes, product features, schema, policy enablement or execution.

## Scope and contracts
FxAutoGovernanceController: 6 existing operations (2 reads, 4 commands), all 6 reviewed static OpenAPI. Native FX total from frozen routes: 12; other FX controller review/qualification remains open. 0 accepted AUDITED in this increment. Foundation 86 operations; static route membership and operationId uniqueness verified before save. MVC reconciliation test covers request/response record shape, paths, parameters and nested limits/targets.
Expected idempotency, stale policy revision, existing activation and stale epoch conflicts map to RFC9457 409, preserving diagnostic service message and IllegalStateException compatibility; invariant failures remain 500. No new permissions or changes to existing authority.

## Evidence and limitations
Existing FxAutoOwnerAdmissionQualificationTest draft replay, approval exact replay and terminal revocation stale epoch scenarios now assert typed exception. RmHttpErrorHandlerTest#fxGovernanceConflictsAreTypedAndInvariantFailuresRemainInternal covers all four codes, no-store and invariant redaction. Existing owner admission, isolation and concurrency tests retained. Native positive/negative HTTP lifecycle, simulation recovery scope disposition and full FX owner scenario reconciliation remain open.
Source baseline CI: 26 queued workflows; no successful exact-SHA report or artifact observed. Java tests not run locally; no test PASS/skip counts or accepted exact SHA asserted. Production admission unchanged.

## Conclusion
NEEDS_REWORK / QUALIFICATION_PENDING. Governance REST documentation complete for existing six operations, not full FX readiness. Next: validate exact-SHA evidence and run existing approved lifecycle through actual Native HTTP, then accept only fully qualified routes/controllers in central register. No automatic repricing, activation or other expansion authorized.

## R04.1A — accepted order price integrity candidate

Parent 896e01932615322a20ecbb43fa6675e6653ace27. Native HTTP PostgreSQL ready-picker journey now changes the same offer after committed checkout: buyer denial, two guardrail revisions, manual KZT approval (100 to 125), stale approval denial, price history and independent complete order/line fingerprints. Candidate only, execution and AUDITED admission pending. Rate correction and auto governance HTTP lifecycle remain open. No production code or gate changes.

## R04.1B–E — integrated FX lifecycle candidate

Parent 0b54f7973b32127c847a75092005bd291ee30225. Extend same accepted order journey with controlled NBRK rate revision and native reads, currency admission, seller anchor policy, governance draft/discovery/replay/stale revision, owner approval and PAUSED activation, persistent sealed diagnostic simulation/replay, terminal revocation/replay/stale epoch and post-revoke simulation denial. Independent SQL order/line fingerprints before manual price approval and after it; no auto execution authorized. Controlled rates are isolated test inputs, not live NBRK evidence. Candidate source only; exact-SHA execution pending, no AUDITED promotion or gate changes.

## R04.2 — seller calculation and decision candidate

Parent f83c5d8e91167b170540fff2010e3b66a73e1250. Existing expected stale rate/policy, decision/key, negotiation and guardrail conflicts previously fell through the generic internal error handler. Typed IllegalStateException-compatible conflicts now map to RFC9457 409; invariant errors remain internal. Native HTTP scenario adds calculation replay, stale source/policy denial, buyer denial, guardrail rollback SQL oracle, bounded approval and receipt replay/conflict, immutable accepted order. Source candidate only, execution and reviewed contract reconciliation pending; no new routes or gates modified.

## R04.3A–B — reviewed FX contracts and error matrix candidate

Parent 3a1f1f4c5d27c74b073e12bac5721e8dea9fb0ce. Add six existing seller and official-rate operations to reviewed foundation OpenAPI (12 FX routes total), explicit record fields, request constraints, session/CSRF/Origin, expected conflict codes and exact-date rate absence semantics. Expand existing MVC route/record/parameter reconciliation to all FX paths and JSON ResponseEntity rate read. Add error handler regression for every typed seller conflict, no-store and invariant 500 redaction. Existing CUR-R2A/R2B service race scenarios include correction vs approval, negotiation vs approval, checkout, seller suspension, available quote and identical calculation concurrency. Source review only; actual job/attempt artifacts and exact-SHA evidence still required. No AUDITED promotion or issue closure.

## GAZ-01 §34.29 — contract inventory reconciliation

Parent `f0fe1847e3529d8a05cab236c19249a8dfc9fb58`. Confirmed 12/12 FX authored method/path pairs in Foundation and frozen Native inventory, plus 5 Currency Policy routes. Corrected canonical register count to 12, preserving NEEDS_REWORK. Currency and governance controller/selected owner source reviewed; six seller/rate routes static only, source paths unresolved. Existing R04 evidence candidates unchanged, no local execution or accepted exact SHA. No AUDITED promotion.

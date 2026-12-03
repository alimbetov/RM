# RM-P1 IAM FINAL.01 — invitation decision consistency

Baseline f89fd316a6264a1e9f6547eb435880aa042816e3: 37 successful push workflows. Main merge f7d48dd317260139f90f560c0a4b1ec455575efa has identical file content at baseline; main qualification pending at start.

Use the same post-admission decision instant for expiration validation and persisted acceptance under existing account/workspace fences. Preserve generation checks, legacy compatibility, recovery checks, and exact replay semantics. Extend the existing versioned invitation scenario to assert decision before expiration, unchanged decision and version on replay, and exactly one join audit event. No schema, API, permission or qualification gate change. Runtime NOT_EXECUTED for candidate; production HOLD. Full IAM closure not claimed.

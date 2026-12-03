# FINAL.2-Q2.1 — Checkout lock order and cross-object receipt closure

Baseline 0dd45d6f85f58dcdab266227a152a620d5f84daa.

New legacy checkout: email stripe / identity account -> checkout stripe -> workspace -> storefront -> offer/catalog. Existing committed legacy receipt replay does not recreate IAM identity. Verified Native/OIDC checkout and accepted quote: admitted buyer account/current email -> checkout stripe -> workspace. Provisioning remains inside the order transaction; failed validation, collision or rollback leaves no new identity/order. Receipt fingerprints and uniqueness unchanged. PostgreSQL race holds the Native-equivalent account fence and uses existing verified service admission; it is not a Native HTTP race.

Preparation receipts: tenant-wide primary key remains the arbiter for distinct orders. A DuplicateKeyException from the three receipt insertion sites becomes a typed 409 and escapes the transaction, rolling back status, inventory and audit writes. No catch-and-continue after failed SQL. A real PostgreSQL blocking test covers start versus no-show on different orders, same key, winner commit and rollback. Existing pickup credential/handover unique keys are separate namespaces and remain a follow-up review; no change to their constraints.

No new tables, routes or migrations. Runtime qualification pending; Production HOLD.

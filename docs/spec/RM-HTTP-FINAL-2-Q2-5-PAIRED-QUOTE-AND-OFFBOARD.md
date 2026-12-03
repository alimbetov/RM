# FINAL.2-Q2.5 — paired negotiated checkout and offboard fence

Baseline ff03e9cb235f06345848f6806069acbff270bebb. Radar mixed p95 201.713 ms > 200 ms; job rerun on baseline, no threshold or Radar code change. Baseline exact SHA not yet qualified.

Existing Native HTTP ready-order qualification now exercises accepted quote checkout (native buyer) and the same service contract with a separately signed OIDC buyer and production email registration proof. Both deny another buyer, reject stale negotiated price, replay same key and deny fresh-key reuse of consumed quote. Both orders link to their own current verified identity and agreed price. No OIDC HTTP route is added. The existing proposal and order QR admissions recheck actor expiry after account fencing; exactly one verified current email required (existing DB constraint).

READY and REVERSE tests add PG offboard rollback versus late transfer (409), committed offboard versus assignment to departed employee (403), actual blocking and unchanged order/receipt. Existing recovery/rehire and scope races remain intact. Assignment-first/offboard and handover-first/offboard distinct commit-order evidence still open. No new routes, schema or permissions; existing SALES_PROPOSAL_RESPOND grant used in fixture. Runtime pending, Production HOLD.

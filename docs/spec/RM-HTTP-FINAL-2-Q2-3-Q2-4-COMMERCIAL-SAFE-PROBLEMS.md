# FINAL.2-Q2.3/Q2.4 — scope revocation and commercial safe problems

Baseline 9511479f930b35dc62f67d8010ae1b9c2b325408. CI of baseline still in progress when this increment was prepared.

Native HTTP QR lifecycle adds actual PostgreSQL blocking tests for warehouse-scope revoke vs start picking: committed revocation -> 403 with no receipt or order version change; rolled-back revocation -> admitted start and exact replay. Existing account/workspace fences retained. Offboard/assign races still require qualification.

AUTOORDER and SALES price proposals: 20 existing expected state codes mapped to HTTP 409 using CommercialConflictException and the existing RFC 9457 handler. No change to legacy IllegalArgumentException contracts; missing inputs, security denials and internal consistency failures retain their existing classifications. Organization currency policy and other commercial service errors are not exhaustively closed. Native stale-price HTTP check asserts no checkout receipt. Five proof-bearing records redact toString only; accessors and JSON contracts remain intact. No general logging-policy or serialization changes.

No new routes, services, migrations or business functions. Runtime qualification pending; Production HOLD.

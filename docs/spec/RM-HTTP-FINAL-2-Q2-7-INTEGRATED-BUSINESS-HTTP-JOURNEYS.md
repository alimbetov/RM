# FINAL.2-Q2.7 — integrated business HTTP journey expansion

Baseline c8bf47271818ccbed9a11e2ffd86fb97dff472c6; CI not reported at initial inspection. This increment extends existing Native HTTP integration tests rather than introducing another Spring context. No new business functionality or admission.

- A/F/H: reuse actual Native registration/session, enterprise, staff, RBAC, offboarding/rehire and scope revocation tests.
- B/F: move initial task creation/start/completion and replay through REST. Add CRM interaction -> linked task -> employee execution, read link and assert persistent link and completed state.
- C/D: prepare warehouse, currency, KMS readiness, catalog item/price/publication, storefront/offer publication, receipt and QR via REST. Check stock receipt and QR replay. Public storefront card remains a service read fixture (separate qualification flag).
- E: extend successful handover through buyer return, review/approval, proof, receipt, inspection and restock; deny rehired employee before receipt; check no stock posting until post, exact replay, one posting and completed original order. Existing reverse-pick branch remains.
- G: retain existing ordered PostgreSQL revocation/start races, rehire race, and service-level rollback/crash/retry tests. No new independent JVM or fault-injection test in this commit.
- Q: existing full H2/PostgreSQL CI includes these scenarios; new SHA not compiled or executed locally. No blanket qualification claims. The previous pending CI also needs verification. OIDC and public/binary endpoints remain separately scoped.

Production HOLD.

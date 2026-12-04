# RM-FAS-TASKS-FINAL.3 — CRM follow-up and reconciliation

Parent: 259f2235d2042bae38d32a6bd617436f6b57890f. Existing MVP only. Typed 409 for inactive source, cross-interaction replay and invalid reconciliation source. Second committed-link lookup on inactive source after the initial lookup closes a potential READ COMMITTED replay window; targeted concurrent retry proof remains open. No schema or route changes.

Candidate evidence: existing native journey extended with actual CRM cancellation, unchanged task/link/history fingerprints, closed-source exact replay versus fresh-key denial, pending keyset traversal, employee and invalid source rejection, continued employee execution, explicit reconciliation, reason and exact replay. Service test t35 extends ordinary cancel vs complete to source reconciliation vs complete, with same case inventory. Existing t34 rollback and t38 source/create ordering retained. Typed conflict assertions strengthened. No new test methods.

Remaining: execution on exact SHA; dedicated concurrent closed-source replay window and reverse ordering, peer-manager source scope, wrong-source native coverage, rollback at HTTP reconciliation event insert, aggregate OpenAPI/error reconciliation and per-operation artifact admission. No AUDITED promotion or shared register edit.

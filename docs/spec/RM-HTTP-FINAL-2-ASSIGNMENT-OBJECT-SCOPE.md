# RM-HTTP-FINAL.2 — assignment object authorization

Baseline f8d5131dcaac4f2fcf89301be56b2143703ac514. Prior functional CI 24/24 workflows successful; diagnostic admission is not strict admission.

Normal assignment now requires management scope (TASK_MANAGE, TASK_READ, eligible management role) and locked live object scope for all VerifiedActor transports before replay lookup and version disclosure. Owner recovery retains explicit recovery admission. Recipient hierarchy and TASK_EXECUTE parity for ordinary OIDC create/assign remain outstanding; this is not complete transport equivalence.

Existing test identities preserved. Legacy ownerless/unassigned task must be recovered through explicit owner command with working role. Concurrent two-manager fixture establishes legitimate live object scope for both participants and preserves single CAS winner. Cross-manager negative cases cover keyed and unkeyed assignment with no write or event. No functional test skips or route changes. Source inventory updated. New SHA runtime qualification pending; production HOLD.

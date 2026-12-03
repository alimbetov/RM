# RM-HTTP-FINAL.2 — assignment recipient authorization

Baseline cb8c84bb64525867ba8e419d7941cf7c48ef0999. Normal assign and its adapter now require live direct reporting scope (or self) and effective TASK_EXECUTE for both Native and OIDC. Explicit owner recovery remains distinct. Membership and recipient checks precede receipt replay. No implicit permission grants. Existing fixture changes establish real role grants/reporting lines; legacy workforce simulations call explicit owner recovery. The two-manager race now distinguishes CAS conflict from loss of live scope; one mutation and one assignment event remain mandatory. Existing replay test proves denial before explicit scope/grant and after reporting revocation. Existing test method identities unchanged.

Create remains transport-dependent for recipient admission; stop/requeue and recovery read closure still pending. No runtime qualification of new SHA; production HOLD.

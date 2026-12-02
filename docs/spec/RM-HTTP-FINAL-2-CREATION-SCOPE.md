# FINAL.2 — transport-neutral task creation

Base 84e0faf96362d98a2b96b56d92d551fe8220c24c. Ordinary creation now uses one transactional scope admission for all VerifiedActor transports: sorted account fences, effective management scope, active membership, live direct-report or self, and recipient TASK_EXECUTE. The same checks precede CRM follow-up replay/source queries; the source command remains transactional. Creation replay requires current scope before returning an existing task. No automatic grants.

Preparation commits e09e86c, 35b25d7, fa81492, 84e0faf correct explicit reporting and working-role fixtures, preserve prior concurrency and role-revocation assertions. The prior Radar c208 error was TASK_REPORTING_SCOPE_DENIED. Existing test identities retained. Runtime qualification pending. Recovery stop/requeue and query parity remain open. Production HOLD.

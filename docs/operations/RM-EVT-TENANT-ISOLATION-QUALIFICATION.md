# IE-06 — EVT tenant isolation qualification

Status: development candidate; production HOLD.

0240 enforces current active HUMAN membership for new audience rows at the DB boundary and validates APPLIED schema-v2 candidate receipts at commit. Historical membership is not rewritten.

The diagnostic test installs tenant-specific read-only NOLOGIN roles and RLS policies for all nine EVT tables inside an ephemeral PostgreSQL transaction, asserts unfiltered and cross-tenant reads, GUC spoofing, denied writes, and rolls back the role/policy DDL. It is not a deployed role architecture, not a test of real LOGIN connection authentication, not recipient-level RLS, and not a proof of pool isolation across production logins. The role switch is performed by the privileged CI session.

Production design must choose trusted tenant binding (not a mutable client GUC), isolated actual LOGIN identities/connection routing, writer/reader/dispatcher capabilities, explicit RLS owner/BYPASSRLS handling, pool reset and two-tenant resource budgets. Do not attach grants to the shared datasource or enable production RLS merely because the diagnostic passes. Service-level IAM, tenant-qualified queries and composite FKs remain required.

No autonomous worker, scheduler, ACTIVE policy, external delivery, or production admission is enabled. Direct SQL tests and synthetic concurrent tenant tests do not replace system actor qualification.

# EVT worker discovery admission

Development only, production HOLD. This increment depends on 0240 qualification and does not schedule any worker.

One SERVICE account has one immutable tenant binding in public.iam_evt_worker_scope. Provisioning by trusted administrators is not implemented in application APIs. Binding defaults disabled, can be disabled by an authorized DBA; rotation requires another account. No human impersonation. OIDC audience/client dedicated to EVT, separate from user and Intelligence audience. Only exact effective EVT_WORKER_DISCOVER in the bound tenant, active account/member/organization/workspace, enforced RBAC and no active global role. Bindings are locked until transaction commit. Token purpose and expiration checked on admission.

Canonical worker admission is inside the canonical receipt transaction (including rejection path), using the existing consumer. Only SALES ORDER_PLACED discovery; no automatic inbox delivery, no policy ACTIVE, no external transport. Generic canonical consumer open/consume rejects evt: names; old manual qualification path is independently default-off and must remain disabled for production. Trusted internal Java code and DB owner remain trusted boundaries.

Tests use local signed tokens and synthetic roles. Real OIDC issuer, runtime DB role/datasource, provisioning audit, pool isolation, scheduler/resource quotas, recipient reauthorization for automated materialization and production activation remain separate gates.

Human authorization explicitly rejects EVT_WORKER_DISCOVER even when granted by mistake. Two concurrently executing tenant-bound service accounts must discover only their own facts; disabling one binding must not disable the other. No quotas or production pool isolation are implied by this functional test.

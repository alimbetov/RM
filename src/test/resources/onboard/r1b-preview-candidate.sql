-- Development-only R1B candidate, deliberately NOT included in Liquibase master.
-- Execute only against an isolated PostgreSQL qualification database.
CREATE TABLE IF NOT EXISTS crm.onboard_template_context_r1b (
 id uuid PRIMARY KEY, tenant_id uuid NOT NULL, actor_id uuid NOT NULL,
 locale varchar(2) NOT NULL CHECK(locale IN ('ru','kk','en')),
 created_at timestamptz NOT NULL, expires_at timestamptz NOT NULL CHECK(expires_at>created_at),
 UNIQUE(tenant_id,actor_id,id)
);
CREATE TABLE IF NOT EXISTS crm.onboard_validation_r1b (
 id uuid PRIMARY KEY, tenant_id uuid NOT NULL, actor_id uuid NOT NULL,
 context_id uuid NOT NULL, parent_id uuid,
 state varchar(16) NOT NULL CHECK(state IN ('INVALID','READY','CANCELED','SUPERSEDED','EXPIRED')),
 generation bigint NOT NULL CHECK(generation>=1),
 preview_id uuid UNIQUE, request_key varchar(100) UNIQUE,
 payload bytea NOT NULL CHECK(octet_length(payload) BETWEEN 1 AND 2097152),
 payload_digest char(64) NOT NULL CHECK(payload_digest ~ '^[0-9a-f]{64}$'),
 warnings_digest char(64) NOT NULL CHECK(warnings_digest ~ '^[0-9a-f]{64}$'),
 created_at timestamptz NOT NULL, expires_at timestamptz NOT NULL CHECK(expires_at>created_at),
 UNIQUE(tenant_id,actor_id,id),
 FOREIGN KEY(tenant_id,actor_id,context_id) REFERENCES crm.onboard_template_context_r1b(tenant_id,actor_id,id),
 FOREIGN KEY(tenant_id,actor_id,parent_id) REFERENCES crm.onboard_validation_r1b(tenant_id,actor_id,id),
 CHECK((preview_id IS NULL)=(request_key IS NULL)),
 CHECK(state<>'READY' OR preview_id IS NOT NULL),
 CHECK(state<>'INVALID' OR preview_id IS NULL),
 CHECK(request_key IS NULL OR request_key ~ '^[A-Za-z0-9_-]{8,100}$')
);
CREATE INDEX IF NOT EXISTS onboard_validation_r1b_scope_idx
 ON crm.onboard_validation_r1b(tenant_id,actor_id,expires_at,id);
-- Candidate schema intentionally omits receipt/document claims, COMMITTED,
-- production grants, cleanup, triggers and migration admission. R1C must
-- review retention and database-level immutable payload/transition guards.

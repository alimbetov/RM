-- Development-only R1B candidate, deliberately NOT included in Liquibase master.
-- Execute only against an isolated PostgreSQL qualification database.
CREATE TABLE IF NOT EXISTS crm.onboard_template_context_r1b (
 id uuid PRIMARY KEY, tenant_id uuid NOT NULL, actor_id uuid NOT NULL,
 locale varchar(2) NOT NULL CHECK(locale IN ('ru','kk','en')),
 membership_id uuid NOT NULL, membership_version bigint NOT NULL CHECK(membership_version>=0),
 account_version bigint NOT NULL CHECK(account_version>=0),
 created_at timestamptz NOT NULL, expires_at timestamptz NOT NULL CHECK(expires_at>created_at),
 UNIQUE(tenant_id,actor_id,id)
);
CREATE TABLE IF NOT EXISTS crm.onboard_validation_r1b (
 id uuid PRIMARY KEY, tenant_id uuid NOT NULL, actor_id uuid NOT NULL,
 context_id uuid NOT NULL, parent_id uuid,
 state varchar(16) NOT NULL CHECK(state IN ('INVALID','READY','CANCELED','SUPERSEDED','EXPIRED','COMMITTED')),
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
 CHECK(state NOT IN ('READY','COMMITTED') OR preview_id IS NOT NULL),
 CHECK(state<>'INVALID' OR preview_id IS NULL),
 CHECK(request_key IS NULL OR request_key ~ '^[A-Za-z0-9_-]{8,100}$')
);
CREATE INDEX IF NOT EXISTS onboard_validation_r1b_scope_idx
 ON crm.onboard_validation_r1b(tenant_id,actor_id,expires_at,id);

-- R1C candidate: receipt and document identity intentionally have no FK to
-- expiring validation/context rows. All writes share the owning Native TX.
CREATE TABLE IF NOT EXISTS crm.onboard_receipt_r1c (
 id uuid PRIMARY KEY, tenant_id uuid NOT NULL, actor_id uuid NOT NULL,
 validation_id uuid NOT NULL, preview_id uuid NOT NULL UNIQUE,
 request_key varchar(100) NOT NULL UNIQUE, confirmation_digest char(64) NOT NULL,
 plan_digest char(64) NOT NULL, warnings_digest char(64) NOT NULL,
 warehouse_id uuid, document_ref varchar(120), locale varchar(2) NOT NULL,
 price_at timestamptz, committed_at timestamptz NOT NULL,
 row_count integer NOT NULL CHECK(row_count BETWEEN 1 AND 1000),
 price_count integer NOT NULL CHECK(price_count BETWEEN 0 AND row_count),
 group_count integer NOT NULL CHECK(group_count BETWEEN 0 AND row_count),
 receipt_count integer NOT NULL CHECK(receipt_count BETWEEN 0 AND row_count),
 UNIQUE(tenant_id,actor_id,validation_id), UNIQUE(tenant_id,id),
 CHECK((receipt_count>0)=(warehouse_id IS NOT NULL AND document_ref IS NOT NULL)),
 CHECK((price_count>0)=(price_at IS NOT NULL)),
 CHECK(confirmation_digest ~ '^[0-9a-f]{64}$' AND plan_digest ~ '^[0-9a-f]{64}$' AND warnings_digest ~ '^[0-9a-f]{64}$')
);
CREATE TABLE IF NOT EXISTS crm.onboard_receipt_row_r1c (
 tenant_id uuid NOT NULL, receipt_id uuid NOT NULL, row_no integer NOT NULL CHECK(row_no BETWEEN 3 AND 1002),
 item_id uuid NOT NULL, sku varchar(80) NOT NULL, title varchar(240) NOT NULL,
 model_code varchar(80), group_id uuid, assignment_revision bigint,
 price_id uuid, price numeric(19,4), movement_id uuid, quantity numeric(19,4),
 balance_before numeric(19,4), balance_after numeric(19,4),
 item_version bigint NOT NULL CHECK(item_version BETWEEN 0 AND 1),
 PRIMARY KEY(tenant_id,receipt_id,row_no), UNIQUE(tenant_id,receipt_id,sku),
 UNIQUE(tenant_id,receipt_id,item_id),
 FOREIGN KEY(tenant_id,receipt_id) REFERENCES crm.onboard_receipt_r1c(tenant_id,id),
 CHECK((group_id IS NULL)=(assignment_revision IS NULL)),
 CHECK(assignment_revision IS NULL OR assignment_revision=1),
 CHECK((price_id IS NULL)=(price IS NULL)), CHECK(price IS NULL OR price>=0),
 CHECK((movement_id IS NULL)=(quantity IS NULL)),
 CHECK((movement_id IS NULL)=(balance_before IS NULL)),
 CHECK((movement_id IS NULL)=(balance_after IS NULL)),
 CHECK(quantity IS NULL OR (quantity>0 AND balance_before=0 AND balance_after=quantity))
);
CREATE TABLE IF NOT EXISTS crm.onboard_document_r1c (
 tenant_id uuid NOT NULL, warehouse_id uuid NOT NULL, document_ref varchar(120) COLLATE "C" NOT NULL,
 manifest_digest char(64) NOT NULL CHECK(manifest_digest ~ '^[0-9a-f]{64}$'),
 receipt_id uuid NOT NULL, PRIMARY KEY(tenant_id,warehouse_id,document_ref),
 UNIQUE(tenant_id,receipt_id),
 FOREIGN KEY(tenant_id,receipt_id) REFERENCES crm.onboard_receipt_r1c(tenant_id,id)
 DEFERRABLE INITIALLY DEFERRED
);
-- Single-quoted PL/pgSQL bodies are compatible with the test SQL populator.
CREATE OR REPLACE FUNCTION crm.onboard_validation_guard_r1c() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
 IF NEW.id IS DISTINCT FROM OLD.id OR NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
 OR NEW.actor_id IS DISTINCT FROM OLD.actor_id OR NEW.context_id IS DISTINCT FROM OLD.context_id
 OR NEW.parent_id IS DISTINCT FROM OLD.parent_id OR NEW.preview_id IS DISTINCT FROM OLD.preview_id
 OR NEW.request_key IS DISTINCT FROM OLD.request_key OR NEW.payload IS DISTINCT FROM OLD.payload
 OR NEW.payload_digest IS DISTINCT FROM OLD.payload_digest OR NEW.warnings_digest IS DISTINCT FROM OLD.warnings_digest
 OR NEW.created_at IS DISTINCT FROM OLD.created_at OR NEW.expires_at IS DISTINCT FROM OLD.expires_at
 OR NEW.generation<>OLD.generation+1 OR OLD.state NOT IN (''READY'',''INVALID'')
 OR NEW.state NOT IN (''CANCELED'',''SUPERSEDED'',''EXPIRED'',''COMMITTED'')
 OR (NEW.state=''COMMITTED'' AND OLD.state<>''READY'') THEN
 RAISE EXCEPTION ''ONBOARD_IMMUTABLE_PLAN'' USING ERRCODE=''23514'';
 END IF;
 IF NEW.state=''COMMITTED'' AND NOT EXISTS(SELECT 1 FROM crm.onboard_receipt_r1c r
 WHERE r.tenant_id=NEW.tenant_id AND r.actor_id=NEW.actor_id AND r.validation_id=NEW.id
 AND r.preview_id=NEW.preview_id AND r.request_key=NEW.request_key
 AND r.plan_digest=NEW.payload_digest AND r.warnings_digest=NEW.warnings_digest) THEN
 RAISE EXCEPTION ''ONBOARD_RECEIPT_REQUIRED'' USING ERRCODE=''23514'';
 END IF;
 RETURN NEW;
END;';
CREATE OR REPLACE TRIGGER onboard_validation_guard_r1c BEFORE UPDATE ON crm.onboard_validation_r1b
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_validation_guard_r1c();
CREATE OR REPLACE FUNCTION crm.onboard_receipt_immutable_r1c() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN RAISE EXCEPTION ''ONBOARD_IMMUTABLE_RECEIPT'' USING ERRCODE=''23514''; END;';
CREATE OR REPLACE TRIGGER onboard_receipt_immutable_r1c BEFORE UPDATE OR DELETE ON crm.onboard_receipt_r1c
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
CREATE OR REPLACE TRIGGER onboard_receipt_row_immutable_r1c BEFORE UPDATE OR DELETE ON crm.onboard_receipt_row_r1c
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
CREATE OR REPLACE TRIGGER onboard_document_immutable_r1c BEFORE UPDATE OR DELETE ON crm.onboard_document_r1c
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();

 
-- Receipt roots may only be born against their exact READY source.
CREATE OR REPLACE FUNCTION crm.onboard_receipt_insert_guard_r1d() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
 IF NOT EXISTS(SELECT 1 FROM crm.onboard_validation_r1b v
 WHERE v.tenant_id=NEW.tenant_id AND v.actor_id=NEW.actor_id AND v.id=NEW.validation_id
 AND v.preview_id=NEW.preview_id AND v.request_key=NEW.request_key AND v.state=''READY''
 AND v.payload_digest=NEW.plan_digest AND v.warnings_digest=NEW.warnings_digest) THEN
 RAISE EXCEPTION ''ONBOARD_READY_SOURCE_REQUIRED'' USING ERRCODE=''23514'';
 END IF;
 RETURN NEW;
END;';
CREATE OR REPLACE TRIGGER onboard_receipt_insert_guard_r1d BEFORE INSERT ON crm.onboard_receipt_r1c
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_insert_guard_r1d();
-- Detail append must happen before source consumption, never to committed history.
CREATE OR REPLACE FUNCTION crm.onboard_detail_insert_guard_r1d() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
 IF NOT EXISTS(SELECT 1 FROM crm.onboard_receipt_r1c r JOIN crm.onboard_validation_r1b v
 ON v.tenant_id=r.tenant_id AND v.actor_id=r.actor_id AND v.id=r.validation_id
 WHERE r.tenant_id=NEW.tenant_id AND r.id=NEW.receipt_id AND v.state=''READY'') THEN
 RAISE EXCEPTION ''ONBOARD_RECEIPT_SEALED'' USING ERRCODE=''23514'';
 END IF;
 RETURN NEW;
END;';
CREATE OR REPLACE TRIGGER onboard_detail_insert_guard_r1d BEFORE INSERT ON crm.onboard_receipt_row_r1c
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_detail_insert_guard_r1d();
-- Deferred constraint: verify complete actual detail counts, consumed plan and
-- exact document link at COMMIT. Later preview cleanup cannot invalidate receipt.
CREATE OR REPLACE FUNCTION crm.onboard_receipt_complete_r1d() RETURNS trigger LANGUAGE plpgsql AS '
DECLARE n bigint; prices bigint; groups bigint; receipts bigint; docs bigint;
BEGIN
 SELECT count(*),count(price_id),count(group_id),count(movement_id)
 INTO n,prices,groups,receipts FROM crm.onboard_receipt_row_r1c
 WHERE tenant_id=NEW.tenant_id AND receipt_id=NEW.id;
 IF n<>NEW.row_count OR prices<>NEW.price_count OR groups<>NEW.group_count OR receipts<>NEW.receipt_count
 OR NOT EXISTS(SELECT 1 FROM crm.onboard_validation_r1b v
 WHERE v.tenant_id=NEW.tenant_id AND v.actor_id=NEW.actor_id AND v.id=NEW.validation_id
 AND v.state=''COMMITTED'') THEN
 RAISE EXCEPTION ''ONBOARD_RECEIPT_INCOMPLETE'' USING ERRCODE=''23514'';
 END IF;
 SELECT count(*) INTO docs FROM crm.onboard_document_r1c
 WHERE tenant_id=NEW.tenant_id AND receipt_id=NEW.id
 AND warehouse_id=NEW.warehouse_id AND document_ref=NEW.document_ref;
 IF (NEW.receipt_count>0 AND docs<>1) OR (NEW.receipt_count=0 AND EXISTS(
 SELECT 1 FROM crm.onboard_document_r1c WHERE tenant_id=NEW.tenant_id AND receipt_id=NEW.id)) THEN
 RAISE EXCEPTION ''ONBOARD_DOCUMENT_INCOMPLETE'' USING ERRCODE=''23514'';
 END IF;
 RETURN NULL;
END;';
DROP TRIGGER IF EXISTS onboard_receipt_complete_r1d ON crm.onboard_receipt_r1c;
CREATE CONSTRAINT TRIGGER onboard_receipt_complete_r1d AFTER INSERT ON crm.onboard_receipt_r1c
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_complete_r1d();
CREATE OR REPLACE FUNCTION crm.onboard_document_complete_r1d() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
 IF NOT EXISTS(SELECT 1 FROM crm.onboard_receipt_r1c r WHERE r.tenant_id=NEW.tenant_id
 AND r.id=NEW.receipt_id AND r.receipt_count>0 AND r.warehouse_id=NEW.warehouse_id
 AND r.document_ref=NEW.document_ref) THEN
 RAISE EXCEPTION ''ONBOARD_DOCUMENT_INCOMPLETE'' USING ERRCODE=''23514'';
 END IF;
 RETURN NULL;
END;';
DROP TRIGGER IF EXISTS onboard_document_complete_r1d ON crm.onboard_document_r1c;
CREATE CONSTRAINT TRIGGER onboard_document_complete_r1d AFTER INSERT ON crm.onboard_document_r1c
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION crm.onboard_document_complete_r1d();
CREATE INDEX IF NOT EXISTS onboard_validation_r1d_expiry_idx ON crm.onboard_validation_r1b(expires_at,id);
CREATE INDEX IF NOT EXISTS onboard_validation_r1d_parent_idx ON crm.onboard_validation_r1b(tenant_id,actor_id,parent_id);
CREATE INDEX IF NOT EXISTS onboard_validation_r1d_context_idx ON crm.onboard_validation_r1b(tenant_id,actor_id,context_id);
CREATE INDEX IF NOT EXISTS onboard_context_r1d_expiry_idx ON crm.onboard_template_context_r1b(expires_at,id);
-- No production grants, automatic worker or Liquibase activation.

-- Provisional retained-data limits, not just READY counts. Serialize only
-- technical inserts; apply, receipt replay and cleanup never take this mutex.
CREATE TABLE IF NOT EXISTS crm.onboard_preview_quota_r1d (id smallint PRIMARY KEY CHECK(id=1));
INSERT INTO crm.onboard_preview_quota_r1d(id) VALUES(1) ON CONFLICT DO NOTHING;
CREATE OR REPLACE FUNCTION crm.onboard_preview_quota_guard_r1d() RETURNS trigger LANGUAGE plpgsql AS '
DECLARE a bigint; t bigint; g bigint; ab bigint; tb bigint; gb bigint; added bigint;
BEGIN
 IF current_setting(''transaction_isolation'')<>''read committed'' THEN
 RAISE EXCEPTION ''ONBOARD_QUOTA_REQUIRES_READ_COMMITTED'' USING ERRCODE=''23514'';
 END IF;
 PERFORM id FROM crm.onboard_preview_quota_r1d WHERE id=1 FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION ''ONBOARD_QUOTA_UNAVAILABLE'' USING ERRCODE=''23514''; END IF;
 IF TG_TABLE_NAME=''onboard_template_context_r1b'' THEN
 SELECT count(*) FILTER(WHERE tenant_id=NEW.tenant_id AND actor_id=NEW.actor_id),
 count(*) FILTER(WHERE tenant_id=NEW.tenant_id),count(*)
 INTO a,t,g FROM crm.onboard_template_context_r1b;
 IF a>=20 OR t>=200 OR g>=2000 THEN
 RAISE EXCEPTION ''ONBOARD_CONTEXT_QUOTA'' USING ERRCODE=''23514'';
 END IF;
 ELSE
 added=octet_length(NEW.payload);
 SELECT count(*) FILTER(WHERE tenant_id=NEW.tenant_id AND actor_id=NEW.actor_id),
 count(*) FILTER(WHERE tenant_id=NEW.tenant_id),count(*),
 coalesce(sum(octet_length(payload)) FILTER(WHERE tenant_id=NEW.tenant_id AND actor_id=NEW.actor_id),0),
 coalesce(sum(octet_length(payload)) FILTER(WHERE tenant_id=NEW.tenant_id),0),
 coalesce(sum(octet_length(payload)),0)
 INTO a,t,g,ab,tb,gb FROM crm.onboard_validation_r1b;
 IF a>=20 OR t>=100 OR g>=1000 OR ab+added>8388608 OR tb+added>16777216 OR gb+added>67108864 THEN
 RAISE EXCEPTION ''ONBOARD_PREVIEW_QUOTA'' USING ERRCODE=''23514'';
 END IF;
 END IF;
 RETURN NEW;
END;';
CREATE OR REPLACE TRIGGER onboard_context_quota_r1d BEFORE INSERT ON crm.onboard_template_context_r1b
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_preview_quota_guard_r1d();
CREATE OR REPLACE TRIGGER onboard_validation_quota_r1d BEFORE INSERT ON crm.onboard_validation_r1b
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_preview_quota_guard_r1d();
CREATE OR REPLACE TRIGGER onboard_context_immutable_r1d BEFORE UPDATE ON crm.onboard_template_context_r1b
 FOR EACH ROW EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
CREATE OR REPLACE TRIGGER onboard_receipt_no_truncate_r1d BEFORE TRUNCATE ON crm.onboard_receipt_r1c
 FOR EACH STATEMENT EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
CREATE OR REPLACE TRIGGER onboard_receipt_row_no_truncate_r1d BEFORE TRUNCATE ON crm.onboard_receipt_row_r1c
 FOR EACH STATEMENT EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
CREATE OR REPLACE TRIGGER onboard_document_no_truncate_r1d BEFORE TRUNCATE ON crm.onboard_document_r1c
 FOR EACH STATEMENT EXECUTE FUNCTION crm.onboard_receipt_immutable_r1c();
REVOKE ALL ON crm.onboard_template_context_r1b,crm.onboard_validation_r1b,
 crm.onboard_receipt_r1c,crm.onboard_receipt_row_r1c,crm.onboard_document_r1c,
 crm.onboard_preview_quota_r1d FROM PUBLIC;

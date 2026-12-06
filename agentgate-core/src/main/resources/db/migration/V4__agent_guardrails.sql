-- Agent guardrails (B5): the per-tenant kill switch and the append-only log of agent tool calls.

-- Feature flags per tenant. A missing row means the default (agent access enabled).
CREATE TABLE feature_flags (
    tenant_id          UUID         NOT NULL REFERENCES tenants (tenant_id),
    flag               VARCHAR(64)  NOT NULL CHECK (flag IN ('agent_access_enabled')),
    enabled            BOOLEAN      NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    updated_by_user_id UUID         NOT NULL,
    PRIMARY KEY (tenant_id, flag),
    FOREIGN KEY (tenant_id, updated_by_user_id) REFERENCES users (tenant_id, id)
);

-- One row per MCP tool call by a caller of a tenant. Arguments are stored only as a SHA-256 and a redacted copy
-- (free text replaced by its length, keys by a marker): never raw text or secrets.
CREATE TABLE agent_audit (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id      UUID         NOT NULL REFERENCES tenants (tenant_id),
    at             TIMESTAMPTZ  NOT NULL,
    client_id      VARCHAR(128) NOT NULL,
    subject        UUID         NOT NULL,
    tool           VARCHAR(64)  NOT NULL,
    args_sha256    CHAR(64)     NOT NULL CHECK (args_sha256 ~ '^[0-9a-f]{64}$'),
    args_redacted  JSONB        NOT NULL,
    result_status  VARCHAR(32)  NOT NULL,
    latency_ms     INTEGER      NOT NULL CHECK (latency_ms >= 0),
    correlation_id VARCHAR(64)  NOT NULL
);
CREATE INDEX agent_audit_tenant_id ON agent_audit (tenant_id, id);

CREATE FUNCTION agent_audit_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'agent_audit is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END
$$;

CREATE TRIGGER agent_audit_no_update_or_delete
    BEFORE UPDATE OR DELETE ON agent_audit
    FOR EACH ROW EXECUTE FUNCTION agent_audit_append_only();

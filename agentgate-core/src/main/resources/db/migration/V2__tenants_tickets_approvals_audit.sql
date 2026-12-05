-- B1: tenants, users, technicians, tickets, approvals and the append-only audit trail.
-- Every table carries tenant_id. Composite foreign keys (tenant_id, x_id) make a row unable to point at a record of
-- another tenant, whatever the application does. All times are UTC (timestamptz).

CREATE TABLE tenants (
    tenant_id UUID         PRIMARY KEY,
    name      VARCHAR(120) NOT NULL
);

CREATE TABLE users (
    id           UUID         PRIMARY KEY,
    tenant_id    UUID         NOT NULL REFERENCES tenants (tenant_id),
    display_name VARCHAR(120) NOT NULL,
    role         VARCHAR(16)  NOT NULL CHECK (role IN ('REQUESTER', 'STAFF', 'SUPERVISOR')),
    UNIQUE (tenant_id, id)
);

CREATE TABLE technicians (
    id        UUID         PRIMARY KEY,
    tenant_id UUID         NOT NULL REFERENCES tenants (tenant_id),
    name      VARCHAR(120) NOT NULL,
    skills    TEXT[]       NOT NULL DEFAULT '{}',
    region    VARCHAR(60)  NOT NULL,
    UNIQUE (tenant_id, id)
);

-- Per-tenant ticket numbers (FS-1001, FS-1002, ...), handed out atomically by INSERT ... ON CONFLICT DO UPDATE.
CREATE TABLE ticket_counters (
    tenant_id  UUID   PRIMARY KEY REFERENCES tenants (tenant_id),
    next_value BIGINT NOT NULL CHECK (next_value BETWEEN 1 AND 1000000)
);

CREATE TABLE tickets (
    id                     UUID          PRIMARY KEY,
    tenant_id              UUID          NOT NULL REFERENCES tenants (tenant_id),
    number                 BIGINT        NOT NULL CHECK (number BETWEEN 1 AND 999999),
    title                  VARCHAR(120)  NOT NULL CHECK (char_length(title) >= 5),
    description            VARCHAR(4000) NOT NULL,
    priority               VARCHAR(8)    NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    site_address           VARCHAR(200)  NOT NULL,
    requester_id           UUID          NOT NULL,
    assigned_technician_id UUID,
    status                 VARCHAR(24)   NOT NULL CHECK (status IN
                               ('NEW', 'ASSIGNED', 'IN_PROGRESS', 'COMPLETION_REQUESTED', 'CLOSED', 'CANCELLED')),
    version                BIGINT        NOT NULL,
    created_at             TIMESTAMPTZ   NOT NULL,
    updated_at             TIMESTAMPTZ   NOT NULL,
    created_by_type        VARCHAR(8)    NOT NULL CHECK (created_by_type IN ('HUMAN', 'AGENT')),
    created_by_user_id     UUID          NOT NULL,
    created_by_client_id   VARCHAR(128),
    UNIQUE (tenant_id, number),
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, requester_id) REFERENCES users (tenant_id, id),
    FOREIGN KEY (tenant_id, created_by_user_id) REFERENCES users (tenant_id, id),
    FOREIGN KEY (tenant_id, assigned_technician_id) REFERENCES technicians (tenant_id, id),
    CHECK (created_by_type = 'HUMAN' OR created_by_client_id IS NOT NULL),
    CHECK (status IN ('NEW', 'CANCELLED') OR assigned_technician_id IS NOT NULL)
);
CREATE INDEX tickets_tenant_status ON tickets (tenant_id, status);

CREATE TABLE approvals (
    id                     UUID          PRIMARY KEY,
    tenant_id              UUID          NOT NULL REFERENCES tenants (tenant_id),
    ticket_id              UUID          NOT NULL,
    requested_by_type      VARCHAR(8)    NOT NULL CHECK (requested_by_type IN ('HUMAN', 'AGENT')),
    requested_by_user_id   UUID          NOT NULL,
    requested_by_client_id VARCHAR(128),
    requested_at           TIMESTAMPTZ   NOT NULL,
    note                   VARCHAR(1000) NOT NULL,
    decision               VARCHAR(8)    NOT NULL CHECK (decision IN ('PENDING', 'APPROVED', 'REJECTED')),
    decided_by_type        VARCHAR(8),
    decided_by_user_id     UUID,
    decided_by_client_id   VARCHAR(128),
    decided_at             TIMESTAMPTZ,
    reason                 VARCHAR(1000) NOT NULL,
    version                BIGINT        NOT NULL,
    FOREIGN KEY (tenant_id, ticket_id) REFERENCES tickets (tenant_id, id),
    FOREIGN KEY (tenant_id, requested_by_user_id) REFERENCES users (tenant_id, id),
    FOREIGN KEY (tenant_id, decided_by_user_id) REFERENCES users (tenant_id, id),
    CHECK (requested_by_type = 'HUMAN' OR requested_by_client_id IS NOT NULL),
    -- Agents can never decide: a decision exists only together with a HUMAN decider (AGENTS.md, section 2).
    CONSTRAINT approvals_decided_by_human CHECK (
        (decision = 'PENDING' AND decided_by_type IS NULL AND decided_by_user_id IS NULL AND decided_at IS NULL)
        OR (decision <> 'PENDING' AND decided_by_type = 'HUMAN' AND decided_by_user_id IS NOT NULL
            AND decided_at IS NOT NULL)),
    CHECK (decision <> 'REJECTED' OR char_length(reason) > 0)
);
-- At most one open approval per ticket.
CREATE UNIQUE INDEX approvals_one_pending_per_ticket ON approvals (tenant_id, ticket_id) WHERE decision = 'PENDING';
CREATE INDEX approvals_tenant_decision ON approvals (tenant_id, decision);

-- Append-only. The trigger refuses UPDATE and DELETE for every role (including the table owner); in production the
-- application role additionally has no UPDATE, DELETE or TRUNCATE grant (docs/adr/0002-tenant-isolation-and-audit.md).
-- before_summary and after_summary hold status and assignment only, never user-written text.
CREATE TABLE audit_events (
    id              BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants (tenant_id),
    actor_type      VARCHAR(8)   NOT NULL CHECK (actor_type IN ('HUMAN', 'AGENT')),
    actor_user_id   UUID         NOT NULL,
    actor_client_id VARCHAR(128),
    action          VARCHAR(32)  NOT NULL,
    ticket_id       UUID         NOT NULL,
    before_summary  VARCHAR(500) NOT NULL,
    after_summary   VARCHAR(500) NOT NULL,
    correlation_id  VARCHAR(64)  NOT NULL,
    at              TIMESTAMPTZ  NOT NULL,
    FOREIGN KEY (tenant_id, ticket_id) REFERENCES tickets (tenant_id, id),
    FOREIGN KEY (tenant_id, actor_user_id) REFERENCES users (tenant_id, id),
    CHECK (actor_type = 'HUMAN' OR actor_client_id IS NOT NULL)
);
CREATE INDEX audit_events_tenant_ticket ON audit_events (tenant_id, ticket_id, id);
CREATE INDEX audit_events_tenant_id ON audit_events (tenant_id, id);

CREATE FUNCTION audit_events_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_events is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END
$$;

CREATE TRIGGER audit_events_no_update_or_delete
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION audit_events_append_only();

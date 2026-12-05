-- B2: full-text ticket search, ticket comments and per-caller idempotency keys. tenant_id on every table (ADR 0002).

-- Full-text search over title and description ('english': stemming, so "leaking" finds "leak").
ALTER TABLE tickets
    ADD COLUMN search_vector TSVECTOR
        GENERATED ALWAYS AS (to_tsvector('english', title || ' ' || description)) STORED;
CREATE INDEX tickets_search_vector ON tickets USING GIN (search_vector);
CREATE INDEX tickets_tenant_number ON tickets (tenant_id, number DESC);

-- Comments are written by end users and agents: untrusted data. Never copied into audit_events.
CREATE TABLE comments (
    id               UUID          PRIMARY KEY,
    tenant_id        UUID          NOT NULL REFERENCES tenants (tenant_id),
    ticket_id        UUID          NOT NULL,
    author_type      VARCHAR(8)    NOT NULL CHECK (author_type IN ('HUMAN', 'AGENT')),
    author_user_id   UUID          NOT NULL,
    author_client_id VARCHAR(128),
    body             VARCHAR(4000) NOT NULL CHECK (char_length(body) >= 1),
    created_at       TIMESTAMPTZ   NOT NULL,
    FOREIGN KEY (tenant_id, ticket_id) REFERENCES tickets (tenant_id, id),
    FOREIGN KEY (tenant_id, author_user_id) REFERENCES users (tenant_id, id),
    CHECK (author_type = 'HUMAN' OR author_client_id IS NOT NULL)
);
CREATE INDEX comments_tenant_ticket ON comments (tenant_id, ticket_id, created_at);

-- Idempotency-Key handling (as in Ledgerline), scoped to the caller: (tenant, user/client, key). A key sent by one
-- caller never replays another caller's response.
CREATE TABLE idempotency_keys (
    tenant_id             UUID         NOT NULL REFERENCES tenants (tenant_id),
    caller                VARCHAR(200) NOT NULL,
    idempotency_key       VARCHAR(128) NOT NULL,
    request_hash          VARCHAR(64)  NOT NULL,
    state                 VARCHAR(16)  NOT NULL CHECK (state IN ('IN_PROGRESS', 'COMPLETED')),
    response_status       INTEGER      CHECK (response_status BETWEEN 100 AND 599),
    response_body         BYTEA,
    response_content_type VARCHAR(200),
    response_location     VARCHAR(500),
    created_at            TIMESTAMPTZ  NOT NULL,
    expires_at            TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (tenant_id, caller, idempotency_key),
    CONSTRAINT idempotency_keys_completed_has_status CHECK (state <> 'COMPLETED' OR response_status IS NOT NULL),
    CONSTRAINT idempotency_keys_expiry_after_creation CHECK (expires_at > created_at)
);
CREATE INDEX idempotency_keys_expires_at ON idempotency_keys (expires_at);

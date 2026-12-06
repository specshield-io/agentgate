-- B7: the public playground tenant, demo resets that work without DELETE/TRUNCATE grants, and the playground's
-- spend ledger. ADR 0008. Synthetic data only.

-- The one tenant whose rows may ever be deleted: "demo-public" (DemoData.TENANT_DEMO_PUBLIC, a name-based UUID pinned
-- by PublicDemoIT). It is the playground's tenant and is emptied and seeded again every hour.

-- The audit triggers stay append-only, with one exception: DELETE of demo-public rows inside
-- agentgate_reset_public_demo(), which announces itself with a transaction-local setting. UPDATE is never allowed.
CREATE OR REPLACE FUNCTION audit_events_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'DELETE'
        AND OLD.tenant_id = '28f7ab9d-f3f8-34c1-bf85-9c079c80df82'::uuid
        AND current_setting('agentgate.reset_tenant', true) = OLD.tenant_id::text THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'audit_events is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END
$$;

CREATE OR REPLACE FUNCTION agent_audit_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'DELETE'
        AND OLD.tenant_id = '28f7ab9d-f3f8-34c1-bf85-9c079c80df82'::uuid
        AND current_setting('agentgate.reset_tenant', true) = OLD.tenant_id::text THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'agent_audit is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END
$$;

-- The hourly reset of demo-public. SECURITY DEFINER: it runs as the schema owner (the migration user), so the
-- application role needs no DELETE grant on the audit tables (in prod it has none, ADR 0002). It takes no argument:
-- no other tenant can be reset through it. The caller seeds the tenant again in the same transaction.
CREATE FUNCTION agentgate_reset_public_demo() RETURNS void
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path FROM CURRENT AS
$$
DECLARE
    t CONSTANT uuid := '28f7ab9d-f3f8-34c1-bf85-9c079c80df82';
BEGIN
    PERFORM set_config('agentgate.reset_tenant', t::text, true);
    DELETE FROM agent_audit WHERE tenant_id = t;
    DELETE FROM feature_flags WHERE tenant_id = t;
    DELETE FROM idempotency_keys WHERE tenant_id = t;
    DELETE FROM comments WHERE tenant_id = t;
    DELETE FROM audit_events WHERE tenant_id = t;
    DELETE FROM approvals WHERE tenant_id = t;
    DELETE FROM tickets WHERE tenant_id = t;
    DELETE FROM ticket_counters WHERE tenant_id = t;
    DELETE FROM technicians WHERE tenant_id = t;
    DELETE FROM users WHERE tenant_id = t;
    DELETE FROM tenants WHERE tenant_id = t;
    PERFORM set_config('agentgate.reset_tenant', '', true);
END
$$;

-- The nightly reset of every tenant (ADR 0007), also as the schema owner: TRUNCATE needs no row trigger exception,
-- but in prod the application role has no TRUNCATE grant. The playground's spend ledger is not demo data and stays.
CREATE FUNCTION agentgate_wipe_demo_data() RETURNS void
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path FROM CURRENT AS
$$
BEGIN
    TRUNCATE agent_audit, feature_flags, idempotency_keys, comments, audit_events, approvals, tickets,
        ticket_counters, technicians, users, tenants;
END
$$;

-- What the playground spent per UTC day, from the usage the Anthropic API reports (an estimate: list prices from
-- configuration). It survives restarts and both demo resets, and deliberately has no foreign key to tenants, which
-- the resets empty. day_start is the UTC midnight that starts the day.
CREATE TABLE playground_spend (
    tenant_id  UUID          NOT NULL,
    day_start  TIMESTAMPTZ   NOT NULL,
    spent_usd  NUMERIC(12,6) NOT NULL DEFAULT 0 CHECK (spent_usd >= 0),
    runs       INTEGER       NOT NULL DEFAULT 0 CHECK (runs >= 0),
    updated_at TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (tenant_id, day_start)
);

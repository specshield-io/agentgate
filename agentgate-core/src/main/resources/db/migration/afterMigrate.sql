-- Flyway callback: runs after every migrate, as the migration role (the schema owner), so new tables are covered too.
-- In production the application logs in as a separate, restricted role that is a member of the group role
-- agentgate_runtime; the database bootstrap creates both. Locally and in tests one role owns everything and the group
-- does not exist, so this does nothing. ADR 0002; proven by TwoDatabaseRolesIT.
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'agentgate_runtime') THEN
        RETURN;
    END IF;
    GRANT USAGE ON SCHEMA public TO agentgate_runtime;
    GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA public TO agentgate_runtime;
    GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO agentgate_runtime;
    -- Append-only audit: no UPDATE, DELETE or TRUNCATE for the application (the triggers refuse them as well).
    REVOKE UPDATE, DELETE, TRUNCATE ON audit_events, agent_audit FROM agentgate_runtime;
    -- The only rows the application deletes itself: abandoned and expired idempotency keys. Demo resets run as the
    -- owner through SECURITY DEFINER functions (V5).
    GRANT DELETE ON idempotency_keys TO agentgate_runtime;
    -- Migration history is the owner's alone.
    REVOKE ALL ON flyway_schema_history FROM agentgate_runtime;
END
$$;

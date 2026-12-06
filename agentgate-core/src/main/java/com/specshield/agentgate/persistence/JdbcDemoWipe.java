package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.DemoWipe;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * One TRUNCATE over every data table, in the caller's transaction. The append-only triggers guard rows against UPDATE
 * and DELETE; TRUNCATE of the whole data set is the nightly demo reset, the one deliberate exception (ADR 0007).
 */
@Component
class JdbcDemoWipe implements DemoWipe {

    static final String TABLES = "agent_audit, feature_flags, idempotency_keys, comments, audit_events, approvals,"
            + " tickets, ticket_counters, technicians, users, tenants";

    private final JdbcClient jdbc;

    JdbcDemoWipe(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void wipeAll() {
        jdbc.sql("TRUNCATE " + TABLES).update();
    }
}

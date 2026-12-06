package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.DemoWipe;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The demo resets, in the caller's transaction, through the SECURITY DEFINER functions of migration V5. The append-only
 * triggers still guard every audit row against UPDATE and DELETE; the two exceptions are a TRUNCATE of the whole data
 * set (nightly, ADR 0007) and DELETE of the playground's tenant only (hourly, ADR 0008).
 */
@Component
class JdbcDemoWipe implements DemoWipe {

    private final JdbcClient jdbc;

    JdbcDemoWipe(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void wipeAll() {
        jdbc.sql("SELECT agentgate_wipe_demo_data()").query().singleValue();
    }

    @Override
    public void wipePublicDemo() {
        jdbc.sql("SELECT agentgate_reset_public_demo()").query().singleValue();
    }
}

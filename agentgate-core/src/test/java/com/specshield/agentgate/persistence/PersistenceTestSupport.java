package com.specshield.agentgate.persistence;

import com.specshield.agentgate.CoreTestApplication;
import com.specshield.agentgate.PostgresContainerConfig;
import com.specshield.agentgate.application.DemoData;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** One shared context and database; every test starts from the freshly seeded demo data set. */
@SpringBootTest(classes = CoreTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(PostgresContainerConfig.class)
abstract class PersistenceTestSupport {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DemoData demoData;

    @BeforeEach
    void freshDemoData() {
        // TRUNCATE is not blocked by the row-level append-only trigger; it is how the demo reset will clear data too.
        // Not shedlock: ShedLock remembers the lock rows it has inserted.
        jdbc.sql(
                        "TRUNCATE agent_audit, feature_flags, idempotency_keys, comments, audit_events, approvals, tickets, ticket_counters, technicians,"
                                + " users, tenants")
                .update();
        demoData.seedIfEmpty();
    }
}

package com.specshield.agentgate.web;

import static io.restassured.RestAssured.given;

import com.specshield.agentgate.CoreTestApplication;
import com.specshield.agentgate.PostgresContainerConfig;
import com.specshield.agentgate.TestCallerSource;
import com.specshield.agentgate.application.DemoData;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The REST API over HTTP against PostgreSQL 17, from the freshly seeded demo data set before every test. */
@SpringBootTest(
        classes = CoreTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "agentgate.jobs.enabled=false")
@Import(PostgresContainerConfig.class)
abstract class ApiTestSupport {

    static final UUID A = DemoData.TENANT_CEDAR;
    static final UUID B = DemoData.TENANT_BLUEWATER;
    static final String AGENT_CLIENT = "claude-playground";

    /** Who calls: a demo user of a tenant, as a person or through an agent. */
    enum Persona {
        REQUESTER,
        STAFF,
        SUPERVISOR,
        AGENT_FOR_STAFF,
        AGENT_FOR_SUPERVISOR;

        UUID user(UUID tenant) {
            return switch (this) {
                case REQUESTER -> DemoData.requester(tenant);
                case STAFF, AGENT_FOR_STAFF -> DemoData.staff(tenant);
                case SUPERVISOR, AGENT_FOR_SUPERVISOR -> DemoData.supervisor(tenant);
            };
        }

        boolean agent() {
            return this == AGENT_FOR_STAFF || this == AGENT_FOR_SUPERVISOR;
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DemoData demoData;

    @BeforeEach
    void freshDemoData() {
        RestAssured.port = port;
        jdbc.sql(
                        "TRUNCATE agent_audit, feature_flags, idempotency_keys, comments, audit_events, approvals, tickets, ticket_counters, technicians,"
                                + " users, tenants")
                .update();
        demoData.seedIfEmpty();
    }

    static RequestSpecification as(Persona persona) {
        return as(persona, A);
    }

    static RequestSpecification as(Persona persona, UUID tenant) {
        RequestSpecification spec = given().header(TestCallerSource.TENANT, tenant.toString())
                .header(TestCallerSource.USER, persona.user(tenant).toString())
                .contentType(ContentType.JSON);
        return persona.agent() ? spec.header(TestCallerSource.CLIENT, AGENT_CLIENT) : spec;
    }

    /** Seed ticket {@code index} (0..19) of a tenant; see DemoData.PLAN for its status. */
    static UUID ticket(int index, UUID tenant) {
        return DemoData.id("ticket:" + index + ":" + tenant);
    }

    static UUID ticket(int index) {
        return ticket(index, A);
    }

    static UUID approval(int index, UUID tenant) {
        return DemoData.id("approval:" + index + ":" + tenant);
    }

    static UUID technician(int index, UUID tenant) {
        return DemoData.id("technician:" + index + ":" + tenant);
    }

    long count(String sql, Object... params) {
        var statement = jdbc.sql(sql);
        for (Object param : params) {
            statement = statement.param(param);
        }
        return statement.query(Long.class).single();
    }

    // Seed plan (per tenant): 0-4 NEW, 5-8 ASSIGNED, 9-12 IN_PROGRESS, 13-15 COMPLETION_REQUESTED, 16-18 CLOSED,
    // 19 CANCELLED. Tickets 1, 4, 7, 10, 13, 16, 19 were raised by the agent for the staff user; the others by the
    // requester.
    static final int NEW_OWN = 0;
    static final int ASSIGNED_OWN = 5;
    static final int IN_PROGRESS_OWN = 9;
    static final int PENDING_OWN = 14;
    static final int NEW_BY_AGENT = 1;
}

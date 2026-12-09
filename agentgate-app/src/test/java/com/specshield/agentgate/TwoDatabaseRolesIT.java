package com.specshield.agentgate;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.equalTo;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.application.IdempotencyService;
import com.specshield.agentgate.domain.ActorType;
import io.restassured.RestAssured;
import java.sql.SQLException;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The production database setup (ADR 0002): Flyway runs as the schema owner, the application logs in as a restricted
 * role, and the grants come from the afterMigrate callback. Everything the application does at start-up and on schedule
 * works as that role, and the audit tables stay append-only for it at the privilege level, not only by trigger.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TwoDatabaseRolesIT {

    static final String INSUFFICIENT_PRIVILEGE = "42501";

    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(PostgresContainerConfig.IMAGE).withInitScript("two-database-roles.sql");

    static final TestTokens TOKENS = new TestTokens();

    static {
        POSTGRES.start();
    }

    @RegisterExtension
    static WireMockExtension authServer = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort() + "/agentgate";
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> "agentgate_app");
        registry.add("spring.datasource.password", () -> "app-only-for-tests");
        registry.add("spring.flyway.user", () -> "agentgate_owner");
        registry.add("spring.flyway.password", () -> "owner-only-for-tests");
        TestTokens.register(registry, authServer::baseUrl);
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    IdempotencyService idempotency;

    @Autowired
    DemoData demoData;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        authServer.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
    }

    @Test
    @DisplayName("the application connects as the restricted role; Flyway ran as the owner and the seed was written")
    void startsAsTheApplicationRole() {
        assertThat(jdbc.sql("SELECT current_user").query(String.class).single()).isEqualTo("agentgate_app");
        assertThat(jdbc.sql("SELECT tableowner FROM pg_tables WHERE tablename = 'tickets'")
                        .query(String.class)
                        .single())
                .isEqualTo("agentgate_owner");
        assertThat(jdbc.sql("SELECT count(*) FROM tickets").query(Long.class).single())
                .isPositive();
        given().get("/actuator/health").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    @DisplayName("idempotency keys can be abandoned and purged (the only DELETE the application role holds)")
    void idempotencyKeysCanBeDeleted() {
        Caller caller = new Caller(
                DemoData.TENANT_DEMO_PUBLIC,
                DemoData.staff(DemoData.TENANT_DEMO_PUBLIC),
                ActorType.AGENT,
                "two-roles-test",
                Set.of());
        assertThat(idempotency.begin(caller, "two-roles-key-1", "hash"))
                .isInstanceOf(IdempotencyService.Decision.Proceed.class);
        idempotency.abandon(caller, "two-roles-key-1");
        assertThat(idempotency.begin(caller, "two-roles-key-1", "other-hash"))
                .isInstanceOf(IdempotencyService.Decision.Proceed.class);
        assertThat(idempotency.purgeExpired()).isNotNegative();
    }

    @Test
    @DisplayName("the nightly and hourly demo resets work as the application role (SECURITY DEFINER functions)")
    void demoResetsWork() {
        demoData.resetPublicDemo();
        demoData.reset();
        assertThat(jdbc.sql("SELECT count(*) FROM tickets").query(Long.class).single())
                .isPositive();
    }

    @Test
    @DisplayName("the application role cannot update, delete or truncate the audit tables, or delete tickets")
    void auditIsAppendOnlyByPrivilege() {
        for (String sql : new String[] {
            "UPDATE audit_events SET action = action WHERE false",
            "DELETE FROM audit_events WHERE false",
            "TRUNCATE audit_events",
            "UPDATE agent_audit SET tool = tool WHERE false",
            "DELETE FROM agent_audit WHERE false",
            "DELETE FROM tickets WHERE false",
            "DELETE FROM flyway_schema_history WHERE false"
        }) {
            assertThatThrownBy(() -> jdbc.sql(sql).update())
                    .as(sql)
                    .rootCause()
                    .isInstanceOf(SQLException.class)
                    .extracting(e -> ((SQLException) e).getSQLState())
                    .isEqualTo(INSUFFICIENT_PRIVILEGE);
        }
        // It can still append to both audit tables (the application writes them on every change and tool call).
        assertThat(jdbc.sql("SELECT has_table_privilege('audit_events', 'INSERT')"
                                + " AND has_table_privilege('agent_audit', 'INSERT')")
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }
}

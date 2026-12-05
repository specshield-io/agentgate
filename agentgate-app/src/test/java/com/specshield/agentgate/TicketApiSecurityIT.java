package com.specshield.agentgate;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.specshield.agentgate.application.DemoData;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The ticket API end to end with real bearer tokens: claims to caller (tenant, user, HUMAN portal vs AGENT client),
 * scopes per endpoint, and the human-only approval decision. The application seeds the demo data at startup.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresContainerConfig.class)
class TicketApiSecurityIT {

    static final TestTokens TOKENS = new TestTokens();
    static final UUID A = DemoData.TENANT_CEDAR;
    static final UUID B = DemoData.TENANT_BLUEWATER;
    static final String PORTAL = "agentgate-portal";
    static final String AGENT = "claude-playground";
    static final List<String> ALL = List.of("tickets:read", "tickets:write", "tickets:assign");

    @RegisterExtension
    static WireMockExtension authServer = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void authServerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> TestTokens.ISSUER);
        registry.add(
                "spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> authServer.baseUrl() + "/oauth2/jwks");
    }

    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        authServer.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
    }

    static RequestSpecification bearer(UUID tenant, UUID user, String client, List<String> scopes) {
        return given().auth()
                .oauth2(TOKENS.userToken(tenant == null ? null : tenant.toString(), user.toString(), client, scopes))
                .contentType(ContentType.JSON);
    }

    static UUID ticket(int index, UUID tenant) {
        return DemoData.id("ticket:" + index + ":" + tenant);
    }

    @Test
    @DisplayName("a portal token is a HUMAN caller and a supervisor's portal token can approve")
    void humanSupervisorApproves() {
        UUID approval = DemoData.id("approval:15:" + A);
        Response approved =
                bearer(A, DemoData.supervisor(A), PORTAL, ALL).post("/api/v1/approvals/" + approval + "/approve");

        assertThat(approved.statusCode()).isEqualTo(200);
        assertThat(approved.jsonPath().getString("decidedBy.type")).isEqualTo("HUMAN");
    }

    @Test
    @DisplayName("an agent token for a supervisor, with every scope, cannot list, approve or reject approvals")
    void agentSupervisorCannotDecide() {
        UUID approval = DemoData.id("approval:14:" + A);
        RequestSpecification agent = bearer(A, DemoData.supervisor(A), AGENT, ALL);

        for (Response response : List.of(
                bearer(A, DemoData.supervisor(A), AGENT, ALL).get("/api/v1/approvals"),
                agent.post("/api/v1/approvals/" + approval + "/approve"),
                bearer(A, DemoData.supervisor(A), AGENT, ALL)
                        .body(Map.of("reason", "x"))
                        .post("/api/v1/approvals/" + approval + "/reject"))) {
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.contentType()).startsWith("application/problem+json");
        }
        Response approvals = bearer(A, DemoData.supervisor(A), PORTAL, ALL).get("/api/v1/approvals");
        assertThat(approvals.jsonPath().<String>getList("id")).contains(approval.toString());
    }

    @Test
    @DisplayName("an agent's create is audited as AGENT with its client id")
    void agentActionsAudited() {
        Response created = bearer(A, DemoData.staff(A), AGENT, ALL)
                .body(Map.of("title", "Heat pump noisy", "priority", "LOW", "siteAddress", "5 Example Way"))
                .post("/api/v1/tickets");
        assertThat(created.statusCode()).isEqualTo(201);

        Response audit = bearer(A, DemoData.supervisor(A), PORTAL, ALL)
                .get("/api/v1/audit?ticketId=" + created.jsonPath().getString("id"));
        assertThat(audit.jsonPath().<String>getList("items.actor.type")).containsExactly("AGENT");
        assertThat(audit.jsonPath().<String>getList("items.actor.clientId")).containsExactly(AGENT);
    }

    @Test
    @DisplayName("scopes per endpoint: read-only tokens cannot write or assign; 403 insufficient_scope problem")
    void scopesEnforced() {
        List<String> readOnly = List.of("tickets:read");
        UUID staff = DemoData.staff(A);

        assertThat(bearer(A, staff, AGENT, readOnly).get("/api/v1/tickets").statusCode())
                .isEqualTo(200);
        Response write = bearer(A, staff, AGENT, readOnly)
                .body(Map.of("title", "Door sticks", "priority", "LOW", "siteAddress", "6 Example Way"))
                .post("/api/v1/tickets");
        assertThat(write.statusCode()).isEqualTo(403);
        assertThat(write.header("WWW-Authenticate")).contains("insufficient_scope");
        assertThat(write.contentType()).startsWith("application/problem+json");
        assertThat(bearer(A, staff, AGENT, List.of("tickets:read", "tickets:write"))
                        .body(Map.of(
                                "technicianId", DemoData.id("technician:0:" + A).toString()))
                        .post("/api/v1/tickets/" + ticket(2, A) + "/assign")
                        .statusCode())
                .isEqualTo(403);
        assertThat(bearer(A, staff, AGENT, List.of("tickets:write"))
                        .get("/api/v1/tickets")
                        .statusCode())
                .isEqualTo(403);
    }

    @Test
    @DisplayName("AG-I02 with real tokens: a tenant B supervisor gets 404 for a tenant A ticket")
    void crossTenantIsNotFound() {
        Response response = bearer(B, DemoData.supervisor(B), PORTAL, ALL).get("/api/v1/tickets/" + ticket(0, A));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.jsonPath().getString("type")).isEqualTo("urn:agentgate:problem:not-found");
    }

    @Test
    @DisplayName("tokens that name no tenant user (no tenant, unknown user, user of another tenant) get 403")
    void unknownCallersRefused() {
        List<Response> responses = List.of(
                bearer(null, DemoData.staff(A), AGENT, ALL).get("/api/v1/tickets"),
                bearer(A, UUID.randomUUID(), AGENT, ALL).get("/api/v1/tickets"),
                bearer(B, DemoData.staff(A), PORTAL, ALL).get("/api/v1/tickets"),
                bearer(A, DemoData.staff(A), null, ALL).get("/api/v1/tickets"),
                given().auth().oauth2(TOKENS.validToken()).get("/api/v1/tickets"));
        for (Response response : responses) {
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.jsonPath().getString("type")).isEqualTo("urn:agentgate:problem:forbidden");
        }
    }
}

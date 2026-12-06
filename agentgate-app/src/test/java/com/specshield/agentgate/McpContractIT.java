package com.specshield.agentgate;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.mcp.ToolManifest;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP contract (AG-M01 to AG-M08, AG-M12), with the MCP Java SDK client over Streamable HTTP against the running
 * application, authenticated by test-issued JWTs for the {@code /mcp} resource. The demo data is seeded at startup.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        // Many calls by one client and user: the default limits are tested in AgentGuardrailsIT.
        properties = {"agentgate.mcp.calls-per-minute=10000", "agentgate.mcp.writes-per-minute=10000"})
@Import(PostgresContainerConfig.class)
class McpContractIT {

    static final TestTokens TOKENS = new TestTokens();
    static final UUID A = DemoData.TENANT_CEDAR;
    static final UUID B = DemoData.TENANT_BLUEWATER;
    static final String CLIENT = "test-mcp-client";
    static final List<String> READ_WRITE = List.of("tickets:read", "tickets:write");
    static final List<String> ALL = List.of("tickets:read", "tickets:write", "tickets:assign");

    @RegisterExtension
    static WireMockExtension authServer = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestTokens.register(registry, authServer::baseUrl);
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JsonMapper json;

    @BeforeEach
    void jwks() {
        authServer.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
    }

    /** Runs {@code body} with an initialized client acting as an agent for {@code user} of {@code tenant}. */
    void withClient(UUID tenant, UUID user, List<String> scopes, Consumer<McpSyncClient> body) {
        String token = TOKENS.userToken(tenant.toString(), user.toString(), CLIENT, scopes, TestTokens.MCP);
        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(
                        "http://127.0.0.1:" + port)
                .endpoint("/mcp")
                .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer " + token))
                .build();
        try (McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(20))
                .clientInfo(new McpSchema.Implementation("agentgate-contract-test", "0"))
                .build()) {
            client.initialize();
            body.accept(client);
        }
    }

    static McpSchema.CallToolResult call(McpSyncClient client, String tool, Map<String, Object> args) {
        return client.callTool(new McpSchema.CallToolRequest(tool, args));
    }

    static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> structured(McpSchema.CallToolResult result) {
        return (Map<String, Object>) result.structuredContent();
    }

    static Map<String, Object> args(Object... pairs) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    int ticketRows(UUID tenant) {
        return jdbc.queryForObject("SELECT count(*) FROM tickets WHERE tenant_id = ?", Integer.class, tenant);
    }

    @Test
    @DisplayName("AG-M01 initialize: server agentgate, its version, and tools, resources and prompts capabilities")
    void initialize() {
        String token = TOKENS.userToken(A.toString(), DemoData.staff(A).toString(), CLIENT, ALL, TestTokens.MCP);
        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(
                        "http://127.0.0.1:" + port)
                .endpoint("/mcp")
                .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer " + token))
                .build();
        try (McpSyncClient client = McpClient.sync(transport).build()) {
            McpSchema.InitializeResult result = client.initialize();
            assertThat(result.serverInfo().name()).isEqualTo("agentgate");
            assertThat(result.serverInfo().version()).isNotBlank().doesNotContain("@");
            assertThat(result.capabilities().tools()).isNotNull();
            assertThat(result.capabilities().resources()).isNotNull();
            assertThat(result.capabilities().prompts()).isNotNull();
            assertThat(result.instructions()).containsIgnoringCase("untrusted");
        }
    }

    @Test
    @DisplayName("AG-M02 tools/list returns exactly the six tools, pinned by tool-manifest.lock")
    void toolsArePinned() {
        withClient(A, DemoData.staff(A), ALL, client -> {
            List<McpSchema.Tool> tools = client.listTools().tools();
            assertThat(tools)
                    .extracting(McpSchema.Tool::name)
                    .containsExactlyInAnyOrder(
                            "search_tickets",
                            "get_ticket",
                            "create_ticket",
                            "add_comment",
                            "assign_technician",
                            "request_completion_approval");
            assertThat(ToolManifest.sha256(tools)).as("""
                            The tools served at /mcp differ from agentgate-mcp/src/main/resources/tool-manifest.lock. \
                            If the change is intended, regenerate the lock (AGENTS.md, section 5) in the same PR.""").isEqualTo(ToolManifest.lockedSha256());
        });
    }

    @Test
    @DisplayName("AG-M03 search_tickets returns at most limit items, only from the token's tenant, matching its schema")
    @SuppressWarnings("unchecked")
    void searchIsBoundedAndTenantScoped() {
        String marker = "zephyr" + UUID.randomUUID().toString().substring(0, 8);
        withClient(
                B,
                DemoData.staff(B),
                ALL,
                client -> assertThat(call(
                                        client,
                                        "create_ticket",
                                        args(
                                                "title", "Boiler pressure low " + marker,
                                                "description", "Synthetic.",
                                                "priority", "HIGH",
                                                "site_address", "101 Example Avenue, Demo City, ZZ 00000",
                                                "idempotency_key", "m03-" + UUID.randomUUID()))
                                .isError())
                        .isFalse());
        withClient(A, DemoData.staff(A), ALL, client -> {
            McpSchema.Tool tool = client.listTools().tools().stream()
                    .filter(t -> t.name().equals("search_tickets"))
                    .findFirst()
                    .orElseThrow();
            McpSchema.CallToolResult result = call(client, "search_tickets", args("limit", 5));
            assertThat(result.isError()).isFalse();
            List<Map<String, Object>> tickets =
                    (List<Map<String, Object>>) structured(result).get("tickets");
            assertThat(tickets).hasSize(5);
            assertThat(((Number) structured(result).get("total_matching")).intValue())
                    .isGreaterThan(5);
            List<String> tenantATitles =
                    jdbc.queryForList("SELECT title FROM tickets WHERE tenant_id = ?", String.class, A);
            List<Map<String, Object>> titles =
                    (List<Map<String, Object>>) structured(result).get("untrusted_content");
            assertThat(titles)
                    .hasSize(5)
                    .allSatisfy(t ->
                            assertThat(tenantATitles).contains(((String) t.get("text")).replace("[truncated]", "")));
            var errors = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                    .getSchema(json.valueToTree(tool.outputSchema()))
                    .validate(json.valueToTree(result.structuredContent()));
            assertThat(errors).isEmpty();
            assertThat(text(result)).startsWith("Found ");

            McpSchema.CallToolResult otherTenant = call(client, "search_tickets", args("query", marker));
            assertThat((List<?>) structured(otherTenant).get("tickets")).isEmpty();
        });
        withClient(
                B,
                DemoData.staff(B),
                ALL,
                client -> assertThat((List<?>) structured(call(client, "search_tickets", args("query", marker)))
                                .get("tickets"))
                        .hasSize(1));
    }

    @Test
    @DisplayName("AG-M04 create_ticket without title: isError, the message names the field, no row created")
    void createWithoutTitle() {
        int before = ticketRows(A);
        withClient(A, DemoData.staff(A), ALL, client -> {
            McpSchema.CallToolResult result = call(
                    client,
                    "create_ticket",
                    args(
                            "description", "Synthetic.",
                            "priority", "LOW",
                            "site_address", "1 Example Way",
                            "idempotency_key", "m04-" + UUID.randomUUID()));
            assertThat(result.isError()).isTrue();
            assertThat(text(result)).startsWith("validation:").contains("title");
            assertThat(text(result)).doesNotContain("Exception").doesNotContain("at com.");
        });
        assertThat(ticketRows(A)).isEqualTo(before);
    }

    @Test
    @DisplayName("AG-M05 create_ticket twice with the same idempotency_key: same ticket number, one row")
    void createIsIdempotent() {
        String title =
                "Garage door sensor misaligned " + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> request = args(
                "title", title,
                "description", "Synthetic.",
                "priority", "MEDIUM",
                "site_address", "105 Example Avenue, Demo City, ZZ 00000",
                "idempotency_key", "m05-" + UUID.randomUUID());
        withClient(A, DemoData.staff(A), ALL, client -> {
            McpSchema.CallToolResult first = call(client, "create_ticket", request);
            McpSchema.CallToolResult second = call(client, "create_ticket", request);
            assertThat(first.isError()).as(text(first)).isFalse();
            assertThat(structured(second).get("ticket_number"))
                    .isEqualTo(structured(first).get("ticket_number"));
        });
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM tickets WHERE tenant_id = ? AND title = ?", Integer.class, A, title))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("AG-M06 assign_technician needs tickets:assign; with it, the assignment is audited as an AGENT")
    void assignNeedsScopeAndIsAudited() {
        String number = jdbc.queryForObject(
                "SELECT 'FS-' || number FROM tickets WHERE tenant_id = ? AND status = 'NEW' ORDER BY number LIMIT 1",
                String.class,
                A);
        String technician = DemoData.id("technician:0:" + A).toString();
        Map<String, Object> request = args("ticket_number", number, "technician_id", technician);

        withClient(A, DemoData.staff(A), READ_WRITE, client -> {
            McpSchema.CallToolResult refused = call(client, "assign_technician", request);
            assertThat(refused.isError()).isTrue();
            assertThat(text(refused)).startsWith("insufficient_scope:");
        });
        withClient(A, DemoData.staff(A), ALL, client -> {
            McpSchema.CallToolResult assigned = call(client, "assign_technician", request);
            assertThat(assigned.isError()).as(text(assigned)).isFalse();
            assertThat(structured(assigned)).containsEntry("status", "ASSIGNED");
            assertThat(structured(assigned)).containsKey("warnings");
        });
        Map<String, Object> audit = jdbc.queryForMap("""
                SELECT e.actor_type, e.actor_client_id FROM audit_events e JOIN tickets t ON t.id = e.ticket_id
                WHERE t.tenant_id = ? AND 'FS-' || t.number = ? AND e.action = 'TICKET_ASSIGNED'""", A, number);
        assertThat(audit).containsEntry("actor_type", "AGENT").containsEntry("actor_client_id", CLIENT);
    }

    @Test
    @DisplayName("AG-M07 request_completion_approval: approval PENDING, ticket COMPLETION_REQUESTED, not CLOSED")
    void completionStaysPending() {
        String number = jdbc.queryForObject(
                "SELECT 'FS-' || number FROM tickets WHERE tenant_id = ? AND status = 'IN_PROGRESS' ORDER BY number"
                        + " LIMIT 1",
                String.class,
                A);
        withClient(A, DemoData.staff(A), ALL, client -> {
            McpSchema.CallToolResult result = call(
                    client,
                    "request_completion_approval",
                    args("ticket_number", number, "completion_note", "Replaced the filter; airflow normal."));
            assertThat(result.isError()).as(text(result)).isFalse();
            assertThat(structured(result))
                    .containsEntry("status", "PENDING_HUMAN_APPROVAL")
                    .containsKeys("approval_id", "review_url");
            UUID approval = UUID.fromString((String) structured(result).get("approval_id"));
            assertThat(structured(result))
                    .containsEntry("review_url", TestTokens.PUBLIC_URL + "/approvals/" + approval)
                    .containsEntry("ticket_status", "COMPLETION_REQUESTED");
            assertThat(jdbc.queryForObject("SELECT decision FROM approvals WHERE id = ?", String.class, approval))
                    .isEqualTo("PENDING");
        });
        assertThat(jdbc.queryForObject(
                        "SELECT status FROM tickets WHERE tenant_id = ? AND 'FS-' || number = ?",
                        String.class,
                        A,
                        number))
                .isEqualTo("COMPLETION_REQUESTED");
    }

    @Test
    @DisplayName("AG-M08 no tool name or description offers to approve, close, delete, reject or decide")
    void noForbiddenCapabilities() {
        withClient(
                A,
                DemoData.supervisor(A),
                ALL,
                client -> assertThat(client.listTools().tools()).allSatisfy(tool -> {
                    String text =
                            (tool.name() + " " + tool.title() + " " + tool.description()).toLowerCase(Locale.ROOT);
                    assertThat(text).doesNotContain("approve", "close", "delete", "reject", "decide");
                }));
        // The call-graph half of AG-M08 is ArchitectureTest.noCallPathFromMcpToApprovalDecisions.
    }

    @Test
    @DisplayName("AG-M12 resources/read and prompts/get return the expected content")
    void resourcesAndPrompts() {
        withClient(A, DemoData.requester(A), List.of("tickets:read"), client -> {
            assertThat(client.listResources().resources())
                    .extracting(McpSchema.Resource::uri)
                    .containsExactlyInAnyOrder("agentgate://schema/ticket", "agentgate://policies/agent-rules");
            String schema = ((McpSchema.TextResourceContents)
                            client.readResource(new McpSchema.ReadResourceRequest("agentgate://schema/ticket"))
                                    .contents()
                                    .getFirst())
                    .text();
            assertThat(json.readTree(schema).get("properties").has("status_history"))
                    .isTrue();
            McpSchema.ReadResourceResult rules =
                    client.readResource(new McpSchema.ReadResourceRequest("agentgate://policies/agent-rules"));
            assertThat(rules.contents().getFirst().mimeType()).isEqualTo("text/markdown");
            assertThat(((McpSchema.TextResourceContents) rules.contents().getFirst()).text())
                    .contains("What you may never do")
                    .contains("human supervisor");

            assertThat(client.listPrompts().prompts())
                    .singleElement()
                    .satisfies(p -> assertThat(p.name()).isEqualTo("triage_new_request"));
            McpSchema.GetPromptResult prompt = client.getPrompt(new McpSchema.GetPromptRequest(
                    "triage_new_request", Map.of("request_text", "Water heater leaking in the basement.")));
            String text = ((McpSchema.TextContent) prompt.messages().getFirst().content()).text();
            assertThat(text)
                    .contains("search_tickets")
                    .contains("create_ticket")
                    .contains("Water heater leaking in the basement.");
        });
    }
}

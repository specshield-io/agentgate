package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.specshield.agentgate.McpTestApplication;
import com.specshield.agentgate.PostgresContainerConfig;
import com.specshield.agentgate.application.AgentAccessService;
import com.specshield.agentgate.application.AuditLog;
import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.AuditEvent;
import com.specshield.agentgate.domain.Role;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** Every tool against PostgreSQL with the demo data, called the way the transport calls it. */
@SpringBootTest(
        classes = McpTestApplication.class,
        properties = {
            "agentgate.demo.seed-on-startup=true",
            "agentgate.jobs.enabled=false",
            "spring.ai.mcp.server.protocol=stateless",
            "spring.ai.mcp.server.annotation-scanner.enabled=false",
            // These tests make many calls as one caller; the limits themselves are tested in AgentRateLimiterTest
            // and, with the defaults, in agentgate-app's AgentGuardrailsIT.
            "agentgate.mcp.calls-per-minute=10000",
            "agentgate.mcp.writes-per-minute=10000"
        })
@Import(PostgresContainerConfig.class)
class McpToolsIT {

    static final UUID CEDAR = DemoData.TENANT_CEDAR;
    static final UUID BLUEWATER = DemoData.TENANT_BLUEWATER;
    static final Set<String> ALL = Set.of("tickets:read", "tickets:write", "tickets:assign");

    @Autowired
    @Qualifier("agentGateTools")
    List<McpStatelessServerFeatures.SyncToolSpecification> specifications;

    @Autowired
    @Qualifier("agentGateResources")
    List<McpStatelessServerFeatures.SyncResourceSpecification> resources;

    @Autowired
    @Qualifier("agentGatePrompts")
    List<McpStatelessServerFeatures.SyncPromptSpecification> prompts;

    @Autowired
    AuditLog audit;

    @Autowired
    AgentAccessService agentAccess;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    static Caller staff(UUID tenant, Set<String> scopes) {
        return new Caller(tenant, DemoData.staff(tenant), ActorType.AGENT, "test-mcp-client", scopes);
    }

    static Caller requester(UUID tenant) {
        return new Caller(tenant, DemoData.requester(tenant), ActorType.AGENT, "test-mcp-client", ALL);
    }

    private Map<String, McpStatelessServerFeatures.SyncToolSpecification> byName() {
        return specifications.stream().collect(Collectors.toMap(s -> s.tool().name(), Function.identity()));
    }

    McpSchema.CallToolResult call(String tool, Caller caller, Map<String, Object> args) {
        McpStatelessServerFeatures.SyncToolSpecification spec = byName().get(tool);
        McpSchema.CallToolResult result = spec.callHandler()
                .apply(McpCallContext.of(caller, "it-correlation"), new McpSchema.CallToolRequest(tool, args));
        if (!Boolean.TRUE.equals(result.isError())) {
            var errors = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                    .getSchema(json.valueToTree(spec.tool().outputSchema()))
                    .validate(json.valueToTree(result.structuredContent()));
            assertThat(errors)
                    .as(tool + " structuredContent matches its outputSchema")
                    .isEmpty();
        }
        return result;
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

    private String firstTicket(Caller caller, String status) {
        McpSchema.CallToolResult r = call("search_tickets", caller, args("status", status, "limit", 1));
        return (String) ((List<Map<String, Object>>) structured(r).get("tickets"))
                .getFirst()
                .get("ticket_number");
    }

    private Map<String, Object> newTicket(Caller caller, String title) {
        McpSchema.CallToolResult r = call(
                "create_ticket",
                caller,
                args(
                        "title", title,
                        "description", "Synthetic request.",
                        "priority", "MEDIUM",
                        "site_address", "100 North Example Avenue",
                        "idempotency_key", "it-" + UUID.randomUUID()));
        assertThat(r.isError()).as(text(r)).isFalse();
        return structured(r);
    }

    @Test
    @DisplayName("six tools, each with a strict input schema and an output schema")
    void definitions() {
        assertThat(byName().keySet())
                .containsExactlyInAnyOrder(
                        "search_tickets",
                        "get_ticket",
                        "create_ticket",
                        "add_comment",
                        "assign_technician",
                        "request_completion_approval");
        assertThat(specifications).allSatisfy(s -> {
            assertThat(s.tool().inputSchema().get("additionalProperties")).isEqualTo(false);
            assertThat(s.tool().outputSchema()).isNotEmpty();
        });
    }

    @Test
    @DisplayName("search respects the limit and the tenant; a requester only sees their own tickets")
    @SuppressWarnings("unchecked")
    void search() {
        McpSchema.CallToolResult r = call("search_tickets", staff(CEDAR, ALL), args("limit", 3));
        List<Map<String, Object>> tickets =
                (List<Map<String, Object>>) structured(r).get("tickets");
        assertThat(tickets).hasSize(3);
        assertThat((Number) structured(r).get("total_matching"))
                .satisfies(n -> assertThat(n.longValue()).isGreaterThanOrEqualTo(20));
        assertThat(text(r)).startsWith("Found ");
        assertThat(structured(call("search_tickets", staff(CEDAR, ALL), Map.of()))
                        .get("limit"))
                .isEqualTo(10);
        McpSchema.CallToolResult filtered =
                call("search_tickets", staff(CEDAR, ALL), args("status", "NEW", "priority", "HIGH", "query", "heat"));
        assertThat((List<Map<String, Object>>) structured(filtered).get("tickets"))
                .allSatisfy(t -> assertThat(t.get("status")).isEqualTo("NEW"));
        assertThat(call("search_tickets", staff(CEDAR, ALL), args("limit", 51)).isError())
                .isTrue();
    }

    @Test
    @DisplayName("get_ticket returns comments, history and, for staff, technicians; requesters see no technicians")
    @SuppressWarnings("unchecked")
    void getTicket() {
        Map<String, Object> created = newTicket(requester(CEDAR), "Kitchen sink draining slowly");
        String number = (String) created.get("ticket_number");
        call(
                "add_comment",
                requester(CEDAR),
                args("ticket_number", number, "body", "Still slow.", "idempotency_key", "it-" + UUID.randomUUID()));

        Map<String, Object> asRequester =
                structured(call("get_ticket", requester(CEDAR), args("ticket_number", number)));
        assertThat((List<?>) asRequester.get("technicians")).isEmpty();
        assertThat((List<Map<String, Object>>) asRequester.get("comments"))
                .singleElement()
                .satisfies(c -> assertThat(c)
                        .containsEntry("comment_index", 0)
                        .containsEntry("author_type", "AGENT")
                        .doesNotContainKey("body"));
        assertThat((List<Map<String, Object>>) asRequester.get("untrusted_content"))
                .extracting(u -> u.get("source") + "=" + u.get("text"))
                .containsExactly(
                        "ticket_title=Kitchen sink draining slowly",
                        "ticket_description=Synthetic request.",
                        "ticket_site_address=100 North Example Avenue",
                        "comment=Still slow.");
        assertThat((List<Map<String, Object>>) asRequester.get("status_history"))
                .singleElement()
                .satisfies(s -> assertThat(s).containsEntry("status", "NEW").containsEntry("actor_type", "AGENT"));

        assertThat((List<?>) structured(call("get_ticket", staff(CEDAR, ALL), args("ticket_number", number)))
                        .get("technicians"))
                .hasSize(4);
        McpSchema.CallToolResult other = call("get_ticket", staff(BLUEWATER, ALL), args("ticket_number", number));
        assertThat(other.isError()).isTrue();
        assertThat(text(other)).startsWith("not_found:");
        assertThat(call("get_ticket", staff(CEDAR, ALL), args("ticket_number", "FS-999999"))
                        .isError())
                .isTrue();
    }

    @Test
    @DisplayName("create_ticket: missing title is a validation error naming the field; same key twice is one ticket")
    void createAndIdempotency() {
        McpSchema.CallToolResult missing = call(
                "create_ticket",
                staff(CEDAR, ALL),
                args(
                        "description",
                        "x",
                        "priority",
                        "LOW",
                        "site_address",
                        "1 Example Way",
                        "idempotency_key",
                        "it-missing-title-1"));
        assertThat(missing.isError()).isTrue();
        assertThat(text(missing)).startsWith("validation:").contains("title");

        String key = "it-" + UUID.randomUUID();
        Map<String, Object> request = args(
                "title", "Outdoor faucet leaking",
                "description", "Synthetic.",
                "priority", "LOW",
                "site_address", "1 Example Way",
                "idempotency_key", key);
        McpSchema.CallToolResult first = call("create_ticket", staff(CEDAR, ALL), request);
        McpSchema.CallToolResult second = call("create_ticket", staff(CEDAR, ALL), request);
        assertThat(structured(second).get("ticket_number"))
                .isEqualTo(structured(first).get("ticket_number"));
        assertThat(structured(first).get("replayed")).isEqualTo(false);
        assertThat(structured(second).get("replayed")).isEqualTo(true);

        Map<String, Object> changed = new HashMap<>(request);
        changed.put("priority", "HIGH");
        McpSchema.CallToolResult reused = call("create_ticket", staff(CEDAR, ALL), changed);
        assertThat(text(reused)).startsWith("conflict:");
        // A domain rule the schema does not express (title must not be blank) is still a validation error.
        McpSchema.CallToolResult blank = call(
                "create_ticket",
                staff(CEDAR, ALL),
                args(
                        "title",
                        "     ",
                        "description",
                        "",
                        "priority",
                        "LOW",
                        "site_address",
                        "1 Example Way",
                        "idempotency_key",
                        "it-" + UUID.randomUUID()));
        assertThat(text(blank)).startsWith("validation:");
    }

    @Test
    @DisplayName("assign_technician: scope required; warnings for a mismatch; audited as AGENT with the client id")
    void assign() {
        String number = (String)
                newTicket(requester(CEDAR), "Kitchen sink draining slowly").get("ticket_number");
        String hvacNorth = DemoData.id("technician:0:" + CEDAR).toString(); // hvac, north

        McpSchema.CallToolResult noScope = call(
                "assign_technician",
                staff(CEDAR, Set.of("tickets:read", "tickets:write")),
                args("ticket_number", number, "technician_id", hvacNorth));
        assertThat(text(noScope)).startsWith("insufficient_scope:").contains("tickets:assign");

        McpSchema.CallToolResult byRequester =
                call("assign_technician", requester(CEDAR), args("ticket_number", number, "technician_id", hvacNorth));
        assertThat(text(byRequester)).startsWith("forbidden:");

        McpSchema.CallToolResult assigned =
                call("assign_technician", staff(CEDAR, ALL), args("ticket_number", number, "technician_id", hvacNorth));
        assertThat(assigned.isError()).as(text(assigned)).isFalse();
        assertThat(structured(assigned)).containsEntry("status", "ASSIGNED");
        assertThat(structured(assigned).get("warnings").toString()).contains("SKILL_MISMATCH");

        UUID ticketId = audit.list(CEDAR).stream()
                .filter(e -> e.action() == AuditAction.TICKET_ASSIGNED)
                .max(java.util.Comparator.comparing(AuditEvent::at))
                .orElseThrow()
                .ticketId();
        assertThat(audit.forTicket(CEDAR, ticketId))
                .filteredOn(e -> e.action() == AuditAction.TICKET_ASSIGNED)
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.actor().type()).isEqualTo(ActorType.AGENT);
                    assertThat(e.actor().clientId()).isEqualTo("test-mcp-client");
                    assertThat(e.correlationId()).isEqualTo("it-correlation");
                });

        McpSchema.CallToolResult again =
                call("assign_technician", staff(CEDAR, ALL), args("ticket_number", number, "technician_id", hvacNorth));
        assertThat(text(again)).startsWith("invalid_state:");
        McpSchema.CallToolResult foreignTech = call(
                "assign_technician",
                staff(CEDAR, ALL),
                args(
                        "ticket_number",
                        number,
                        "technician_id",
                        DemoData.id("technician:0:" + BLUEWATER).toString()));
        assertThat(text(foreignTech)).startsWith("not_found:");
    }

    @Test
    @DisplayName("request_completion_approval: pending review, ticket COMPLETION_REQUESTED, never closed")
    void requestCompletion() {
        String number = firstTicket(staff(CEDAR, ALL), "IN_PROGRESS");
        McpSchema.CallToolResult r = call(
                "request_completion_approval",
                staff(CEDAR, ALL),
                args("ticket_number", number, "completion_note", "Replaced the trap; drains normally."));
        assertThat(r.isError()).as(text(r)).isFalse();
        assertThat(structured(r))
                .containsEntry("status", "PENDING_HUMAN_APPROVAL")
                .containsEntry("ticket_status", "COMPLETION_REQUESTED");
        assertThat((String) structured(r).get("review_url"))
                .isEqualTo("http://127.0.0.1:8080/approvals/" + structured(r).get("approval_id"));

        String fresh =
                (String) newTicket(staff(CEDAR, ALL), "Smoke detector chirping").get("ticket_number");
        McpSchema.CallToolResult wrongState = call(
                "request_completion_approval",
                staff(CEDAR, ALL),
                args("ticket_number", fresh, "completion_note", "Done."));
        assertThat(text(wrongState)).startsWith("invalid_state:").contains("NEW");
    }

    @Test
    @DisplayName("callers without a user, or with an unknown user, are refused before anything runs")
    void callers() {
        McpSchema.CallToolResult anonymous = byName().get("search_tickets")
                .callHandler()
                .apply(McpCallContext.of(null, "it"), new McpSchema.CallToolRequest("search_tickets", Map.of()));
        assertThat(text(anonymous)).startsWith("forbidden:");
        Caller unknown = new Caller(CEDAR, UUID.randomUUID(), ActorType.AGENT, "c", ALL);
        assertThat(text(call("search_tickets", unknown, Map.of()))).startsWith("forbidden:");
        // A HUMAN caller reaching /mcp is treated as an AGENT.
        Caller human = new Caller(CEDAR, DemoData.staff(CEDAR), ActorType.HUMAN, "agentgate-portal", ALL);
        String number = (String) newTicket(human, "Bathroom fan not venting").get("ticket_number");
        assertThat(structured(call("get_ticket", human, args("ticket_number", number)))
                        .get("created_by_type"))
                .isEqualTo("AGENT");
    }

    @Test
    @DisplayName("kill switch off: every tool answers disabled at once; on: they work again; each call is audited")
    void killSwitchAndAudit() {
        Actor supervisor = Actor.human(BLUEWATER, DemoData.supervisor(BLUEWATER), Role.SUPERVISOR);
        long before = auditRows(BLUEWATER);
        agentAccess.change(supervisor, false);
        try {
            for (String tool : byName().keySet()) {
                McpSchema.CallToolResult result = call(tool, staff(BLUEWATER, ALL), Map.of());
                assertThat(result.isError()).isTrue();
                assertThat(text(result)).startsWith("disabled:");
            }
        } finally {
            agentAccess.change(supervisor, true);
        }
        assertThat(call("search_tickets", staff(BLUEWATER, ALL), Map.of()).isError())
                .isFalse();
        assertThat(auditRows(BLUEWATER)).isEqualTo(before + 7);
        assertThat(jdbc.sql("SELECT result_status FROM agent_audit WHERE tenant_id = ? ORDER BY id DESC LIMIT 2")
                        .param(BLUEWATER)
                        .query(String.class)
                        .list())
                .containsExactly("ok", "disabled");
    }

    long auditRows(UUID tenant) {
        return jdbc.sql("SELECT count(*) FROM agent_audit WHERE tenant_id = ?")
                .param(tenant)
                .query(Long.class)
                .single();
    }

    @Test
    @DisplayName("AG-M12 resources and the triage prompt have the expected content")
    void resourcesAndPrompt() {
        Map<String, McpStatelessServerFeatures.SyncResourceSpecification> byUri =
                resources.stream().collect(Collectors.toMap(r -> r.resource().uri(), Function.identity()));
        assertThat(byUri).containsOnlyKeys("agentgate://schema/ticket", "agentgate://policies/agent-rules");
        String schema = read(byUri.get("agentgate://schema/ticket"));
        assertThat(json.readTree(schema).get("required").toString()).contains("ticket_number", "status_history");
        assertThat(read(byUri.get("agentgate://policies/agent-rules")))
                .contains("human supervisor")
                .contains("## Untrusted content")
                .contains("Finish a ticket, decide a completion request");

        McpSchema.GetPromptResult prompt = prompts.getFirst()
                .promptHandler()
                .apply(
                        McpCallContext.of(null, "it"),
                        new McpSchema.GetPromptRequest(
                                "triage_new_request", Map.of("request_text", "No heat at 1 Example Way.")));
        String text = ((McpSchema.TextContent) prompt.messages().getFirst().content()).text();
        assertThat(text)
                .contains("search_tickets")
                .contains("create_ticket")
                .contains("<customer_request>\nNo heat at 1 Example Way.\n</customer_request>");
    }

    private String read(McpStatelessServerFeatures.SyncResourceSpecification spec) {
        McpSchema.ReadResourceResult result = spec.readHandler()
                .apply(
                        McpCallContext.of(null, "it"),
                        new McpSchema.ReadResourceRequest(spec.resource().uri()));
        return ((McpSchema.TextResourceContents) result.contents().getFirst()).text();
    }
}

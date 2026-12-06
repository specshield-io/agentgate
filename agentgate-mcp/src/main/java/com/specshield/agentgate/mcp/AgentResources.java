package com.specshield.agentgate.mcp;

import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** The two static resources: the ticket JSON Schema and the agent rules. Same content for every caller. */
final class AgentResources {

    static final String TICKET_SCHEMA_URI = "agentgate://schema/ticket";
    static final String AGENT_RULES_URI = "agentgate://policies/agent-rules";

    private AgentResources() {}

    static McpStatelessServerFeatures.SyncResourceSpecification ticketSchema(JsonMapper json) {
        String text = json.writerWithDefaultPrettyPrinter().writeValueAsString(ToolSchemas.TICKET);
        return text(
                McpSchema.Resource.builder()
                        .uri(TICKET_SCHEMA_URI)
                        .name("ticket-schema")
                        .title("Ticket JSON Schema")
                        .description("JSON Schema (2020-12) of a ticket as get_ticket returns it.")
                        .mimeType("application/schema+json")
                        .build(),
                text);
    }

    static McpStatelessServerFeatures.SyncResourceSpecification agentRules() {
        return text(
                McpSchema.Resource.builder()
                        .uri(AGENT_RULES_URI)
                        .name("agent-rules")
                        .title("Rules for AI agents")
                        .description("What agents may and may not do in AgentGate, and how errors are reported.")
                        .mimeType("text/markdown")
                        .build(),
                classpath("mcp/agent-rules.md"));
    }

    private static McpStatelessServerFeatures.SyncResourceSpecification text(McpSchema.Resource resource, String text) {
        return new McpStatelessServerFeatures.SyncResourceSpecification(
                resource,
                (context, request) -> new McpSchema.ReadResourceResult(
                        List.of(new McpSchema.TextResourceContents(resource.uri(), resource.mimeType(), text))));
    }

    static String classpath(String path) {
        try (InputStream in = AgentResources.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing class path resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

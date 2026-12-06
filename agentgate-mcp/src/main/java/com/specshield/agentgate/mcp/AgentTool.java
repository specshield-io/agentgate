package com.specshield.agentgate.mcp;

import com.specshield.agentgate.domain.Actor;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.Map;
import java.util.Objects;

/**
 * One MCP tool: what agents see ({@code tools/list}) and what runs.
 *
 * @param scope the OAuth scope the token must carry
 * @param idempotent whether the tool takes an {@code idempotency_key} (writes that create something)
 */
record AgentTool(
        String name,
        String title,
        String description,
        String scope,
        Map<String, Object> inputSchema,
        Map<String, Object> outputSchema,
        McpSchema.ToolAnnotations annotations,
        boolean idempotent,
        Handler handler) {

    AgentTool {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(scope, "scope");
        inputSchema = Map.copyOf(inputSchema);
        outputSchema = Map.copyOf(outputSchema);
    }

    /** The tool's work, given validated arguments and an AGENT actor of the caller's tenant. */
    @FunctionalInterface
    interface Handler {
        Output handle(Actor actor, Map<String, Object> arguments);
    }

    /**
     * @param structured the structuredContent, conforming to the output schema
     * @param summary a short text for the agent (also the text content)
     */
    record Output(Map<String, Object> structured, String summary) {}

    /** Whether the tool changes data: write tools also count against the writes-per-minute limit. */
    boolean write() {
        return annotations == null || !Boolean.TRUE.equals(annotations.readOnlyHint());
    }

    McpSchema.Tool toMcp() {
        return McpSchema.Tool.builder()
                .name(name)
                .title(title)
                .description(description)
                .inputSchema(inputSchema)
                .outputSchema(outputSchema)
                .annotations(annotations)
                .build();
    }
}

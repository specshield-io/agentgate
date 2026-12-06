package com.specshield.agentgate.mcp;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.application.Callers;
import com.specshield.agentgate.application.CorrelationIds;
import com.specshield.agentgate.application.IdempotencyService;
import com.specshield.agentgate.application.NotFoundException;
import com.specshield.agentgate.application.StaleVersionException;
import com.specshield.agentgate.application.StoredResponse;
import com.specshield.agentgate.application.UnknownCallerException;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.IllegalTransitionException;
import com.specshield.agentgate.domain.InvalidInputException;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.TicketClosedException;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs every tool call through the same steps, in this order:
 *
 * <ol>
 *   <li>the caller: a token that acts for a user of a tenant ({@code forbidden} otherwise), always as an AGENT;
 *   <li>the tool's scope ({@code insufficient_scope});
 *   <li>the arguments against the tool's input schema ({@code validation});
 *   <li>for tools with an {@code idempotency_key}: replay a completed call with the same key and arguments, refuse the
 *       key with other arguments ({@code conflict});
 *   <li>the handler, which calls the application services (their policies apply exactly as for REST).
 * </ol>
 *
 * Expected failures become tool results with {@code isError: true} and {@code "<kind>: <message>"}; anything else is
 * logged with the correlation id and reported as {@code internal_error} without details.
 */
@Component
public class ToolExecutor {

    static final String IDEMPOTENCY_KEY = "idempotency_key";

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final Callers callers;
    private final IdempotencyService idempotency;
    private final JsonMapper json;

    public ToolExecutor(Callers callers, IdempotencyService idempotency, JsonMapper json) {
        this.callers = callers;
        this.idempotency = idempotency;
        this.json = json;
    }

    McpStatelessServerFeatures.SyncToolSpecification specification(AgentTool tool) {
        ArgumentValidator validator = new ArgumentValidator(tool.inputSchema(), json);
        return McpStatelessServerFeatures.SyncToolSpecification.builder()
                .tool(tool.toMcp())
                .callHandler((context, request) -> call(tool, validator, context, request.arguments()))
                .build();
    }

    McpSchema.CallToolResult call(
            AgentTool tool, ArgumentValidator validator, McpTransportContext context, Map<String, Object> arguments) {
        String correlationId = McpCallContext.correlationId(context);
        MDC.put(CorrelationIds.MDC_KEY, correlationId);
        try {
            Caller caller = McpCallContext.caller(context)
                    .orElseThrow(() ->
                            new ToolError(ToolError.Kind.FORBIDDEN, "This token does not act for a user of a tenant."));
            if (!caller.scopes().contains(tool.scope())) {
                throw new ToolError(
                        ToolError.Kind.INSUFFICIENT_SCOPE,
                        "The token lacks the scope " + tool.scope() + " that " + tool.name() + " needs.");
            }
            Map<String, Object> args = arguments == null ? Map.of() : arguments;
            validator.validate(args);
            Actor actor = actor(caller);
            AgentTool.Output output = tool.idempotent()
                    ? idempotent(tool, actor, caller, args)
                    : tool.handler().handle(actor, caller, args);
            return success(output);
        } catch (ToolError e) {
            return error(e.kind(), e.getMessage());
        } catch (RuntimeException e) {
            return mapped(tool, e, correlationId);
        } finally {
            MDC.remove(CorrelationIds.MDC_KEY);
        }
    }

    private Actor actor(Caller caller) {
        try {
            return callers.actorFor(caller);
        } catch (UnknownCallerException e) {
            throw new ToolError(ToolError.Kind.FORBIDDEN, "This token does not act for a known user of a tenant.");
        }
    }

    /** The REST idempotency mechanism (ADR 0003's caller scoping), keyed per caller, hashing tool and arguments. */
    private AgentTool.Output idempotent(AgentTool tool, Actor actor, Caller caller, Map<String, Object> args) {
        String key = (String) args.get(IDEMPOTENCY_KEY);
        Map<String, Object> withoutKey = new HashMap<>(args);
        withoutKey.remove(IDEMPOTENCY_KEY);
        String hash = idempotency.requestHash("MCP", "tools/" + tool.name(), json.writeValueAsBytes(withoutKey));
        switch (idempotency.begin(caller, key, hash)) {
            case IdempotencyService.Decision.Proceed p -> {
                AgentTool.Output output;
                try {
                    output = tool.handler().handle(actor, caller, args);
                } catch (RuntimeException e) {
                    idempotency.abandon(caller, key);
                    throw e;
                }
                idempotency.complete(
                        caller, key, new StoredResponse(200, json.writeValueAsBytes(output), "application/json", null));
                return output;
            }
            case IdempotencyService.Decision.Replay r -> {
                AgentTool.Output stored = json.readValue(r.response().body(), AgentTool.Output.class);
                Map<String, Object> structured = new LinkedHashMap<>(stored.structured());
                structured.put("replayed", true);
                return new AgentTool.Output(structured, stored.summary() + " (replayed: same idempotency_key)");
            }
            case IdempotencyService.Decision.KeyReused k ->
                throw new ToolError(
                        ToolError.Kind.CONFLICT,
                        "idempotency_key was already used with different arguments; use a new key for a new request.");
            case IdempotencyService.Decision.InProgress i ->
                throw new ToolError(
                        ToolError.Kind.CONFLICT,
                        "A call with this idempotency_key is still in progress; retry shortly.");
        }
    }

    private McpSchema.CallToolResult success(AgentTool.Output output) {
        return McpSchema.CallToolResult.builder()
                .structuredContent(output.structured())
                .addTextContent(output.summary())
                .isError(false)
                .build();
    }

    static McpSchema.CallToolResult error(ToolError.Kind kind, String message) {
        return McpSchema.CallToolResult.builder()
                .addTextContent(kind.code() + ": " + message)
                .isError(true)
                .build();
    }

    private static McpSchema.CallToolResult mapped(AgentTool tool, RuntimeException e, String correlationId) {
        return switch (e) {
            case InvalidInputException v -> error(ToolError.Kind.VALIDATION, v.getMessage() + ".");
            case NotFoundException n -> error(ToolError.Kind.NOT_FOUND, "No such " + n.kind() + " is visible to you.");
            case NotPermittedException n -> error(ToolError.Kind.FORBIDDEN, "Not permitted: " + n.getMessage() + ".");
            case IllegalTransitionException t -> error(ToolError.Kind.INVALID_STATE, t.getMessage() + ".");
            case TicketClosedException c -> error(ToolError.Kind.INVALID_STATE, "The ticket is closed or cancelled.");
            case StaleVersionException s ->
                error(ToolError.Kind.CONFLICT, "The ticket changed meanwhile; read it again and retry.");
            default -> {
                log.error("MCP tool {} failed unexpectedly (correlation id {})", tool.name(), correlationId, e);
                yield error(ToolError.Kind.INTERNAL_ERROR, "Unexpected error. Correlation id: " + correlationId + ".");
            }
        };
    }

    Map<String, Object> toMap(Object value) {
        return json.convertValue(value, MAP);
    }
}

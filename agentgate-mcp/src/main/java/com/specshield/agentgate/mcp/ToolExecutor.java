package com.specshield.agentgate.mcp;

import com.specshield.agentgate.application.AgentAccessService;
import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs every tool call through the same steps, in this order:
 *
 * <ol>
 *   <li>the caller: a token that acts for a user of a tenant ({@code forbidden} otherwise), always as an AGENT;
 *   <li>the tenant's kill switch ({@code disabled}; {@link AgentAccessService}, cached at most one second);
 *   <li>the rate limits per client and user ({@code rate_limited} with {@code retry_after}; {@link AgentRateLimiter});
 *   <li>the tool's scope ({@code insufficient_scope});
 *   <li>the arguments against the tool's input schema ({@code validation});
 *   <li>for tools with an {@code idempotency_key}: replay a completed call with the same key and arguments, refuse the
 *       key with other arguments ({@code conflict});
 *   <li>the handler, which calls the application services (their policies apply exactly as for REST).
 * </ol>
 *
 * Expected failures become tool results with {@code isError: true} and {@code "<kind>: <message>"}; anything else is
 * logged with the correlation id and reported as {@code internal_error} without details. Every call of a tenant's
 * caller, whatever its outcome, writes one {@code agent_audit} row and feeds the anomaly signal.
 */
@Component
public class ToolExecutor {

    static final String IDEMPOTENCY_KEY = "idempotency_key";
    static final String UNKNOWN_CLIENT = "unknown";

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final Callers callers;
    private final IdempotencyService idempotency;
    private final AgentAccessService agentAccess;
    private final AgentRateLimiter rateLimiter;
    private final SuspiciousActivityMonitor anomalies;
    private final AgentAuditLog agentAudit;
    private final Clock clock;
    private final JsonMapper json;

    @SuppressWarnings("java:S107") // one collaborator per guard, each with its own tests
    public ToolExecutor(
            Callers callers,
            IdempotencyService idempotency,
            AgentAccessService agentAccess,
            AgentRateLimiter rateLimiter,
            SuspiciousActivityMonitor anomalies,
            AgentAuditLog agentAudit,
            Clock clock,
            JsonMapper json) {
        this.callers = callers;
        this.idempotency = idempotency;
        this.agentAccess = agentAccess;
        this.rateLimiter = rateLimiter;
        this.anomalies = anomalies;
        this.agentAudit = agentAudit;
        this.clock = clock;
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
        Instant start = clock.instant();
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        Caller caller = McpCallContext.caller(context).orElse(null);
        ToolError.Kind failure = null;
        try {
            return success(run(tool, validator, caller, args));
        } catch (ToolError e) {
            failure = e.kind();
            return error(e.kind(), e.getMessage());
        } catch (RuntimeException e) {
            ToolError mapped = mapped(tool, e, correlationId);
            failure = mapped.kind();
            return error(mapped.kind(), mapped.getMessage());
        } finally {
            afterCall(tool, caller, args, failure, start, correlationId);
            MDC.remove(CorrelationIds.MDC_KEY);
        }
    }

    private AgentTool.Output run(AgentTool tool, ArgumentValidator validator, Caller caller, Map<String, Object> args) {
        if (caller == null) {
            throw new ToolError(ToolError.Kind.FORBIDDEN, "This token does not act for a user of a tenant.");
        }
        if (!agentAccess.enabled(caller.tenantId())) {
            throw new ToolError(
                    ToolError.Kind.DISABLED,
                    "AI agent access is switched off for this company by a supervisor. Tell the user; do not retry"
                            + " until a supervisor switches it on again.");
        }
        rateLimiter.acquire(caller, tool.write());
        if (!caller.scopes().contains(tool.scope())) {
            throw new ToolError(
                    ToolError.Kind.INSUFFICIENT_SCOPE,
                    "The token lacks the scope " + tool.scope() + " that " + tool.name() + " needs.");
        }
        validator.validate(args);
        Actor actor = actor(caller);
        return tool.idempotent()
                ? idempotent(tool, actor, caller, args)
                : tool.handler().handle(actor, args);
    }

    /** The agent audit row and the anomaly signal; neither may change the result the agent gets. */
    private void afterCall(
            AgentTool tool,
            Caller caller,
            Map<String, Object> args,
            ToolError.Kind failure,
            Instant start,
            String correlationId) {
        if (caller == null) {
            log.warn("MCP tool {} called without a tenant caller (correlation id {})", tool.name(), correlationId);
            return;
        }
        String clientId = caller.clientId() == null ? UNKNOWN_CLIENT : caller.clientId();
        try {
            if (failure != null) {
                anomalies.observe(clientId, failure);
            }
            Instant end = clock.instant();
            agentAudit.record(new AgentCall(
                    caller.tenantId(),
                    start,
                    clientId,
                    caller.userId(),
                    tool.name(),
                    ArgumentRedaction.sha256(args, json),
                    json.writeValueAsString(ArgumentRedaction.redact(args)),
                    failure == null ? "ok" : failure.code(),
                    Math.max(0, Duration.between(start, end).toMillis()),
                    correlationId));
        } catch (RuntimeException e) {
            log.error("Could not write the agent audit for {} (correlation id {})", tool.name(), correlationId, e);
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
            case IdempotencyService.Decision.Proceed _ -> {
                AgentTool.Output output;
                try {
                    output = tool.handler().handle(actor, args);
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
            case IdempotencyService.Decision.KeyReused _ ->
                throw new ToolError(
                        ToolError.Kind.CONFLICT,
                        "idempotency_key was already used with different arguments; use a new key for a new request.");
            case IdempotencyService.Decision.InProgress _ ->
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

    private static ToolError mapped(AgentTool tool, RuntimeException e, String correlationId) {
        return switch (e) {
            case InvalidInputException v -> new ToolError(ToolError.Kind.VALIDATION, v.getMessage() + ".");
            case NotFoundException n ->
                new ToolError(ToolError.Kind.NOT_FOUND, "No such " + n.kind() + " is visible to you.");
            case NotPermittedException n -> new ToolError(ToolError.Kind.FORBIDDEN, capitalised(n.getMessage()) + ".");
            case IllegalTransitionException t -> new ToolError(ToolError.Kind.INVALID_STATE, t.getMessage() + ".");
            case TicketClosedException _ ->
                new ToolError(ToolError.Kind.INVALID_STATE, "The ticket is closed or cancelled.");
            case StaleVersionException _ ->
                new ToolError(ToolError.Kind.CONFLICT, "The ticket changed meanwhile; read it again and retry.");
            default -> {
                log.error("MCP tool {} failed unexpectedly (correlation id {})", tool.name(), correlationId, e);
                yield new ToolError(
                        ToolError.Kind.INTERNAL_ERROR, "Unexpected error. Correlation id: " + correlationId + ".");
            }
        };
    }

    private static String capitalised(String message) {
        return message.isEmpty() ? message : Character.toUpperCase(message.charAt(0)) + message.substring(1);
    }
}

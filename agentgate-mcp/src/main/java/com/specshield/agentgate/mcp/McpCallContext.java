package com.specshield.agentgate.mcp;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.application.CorrelationIds;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.web.CallerSource;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpTransportContextExtractor;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * Carries who is calling from the HTTP request to the tool handler. Tools run on another thread than the request (the
 * MCP SDK offloads them), so the caller is resolved on the request thread, from the validated bearer token through the
 * same {@link CallerSource} as the REST API, and travels in the {@link McpTransportContext}.
 *
 * <p>Every MCP caller is an AGENT, whatever its OAuth client: the MCP endpoint serves agents only (defence in depth; the
 * authorization server only issues MCP tokens to MCP clients and the playground anyway).
 */
public final class McpCallContext {

    static final String CALLER = "agentgate.caller";
    static final String CORRELATION_ID = "agentgate.correlationId";

    private McpCallContext() {}

    public static McpTransportContextExtractor<ServerRequest> extractor(CallerSource callers) {
        return request -> {
            Map<String, Object> values = new HashMap<>();
            callers.current(request.servletRequest())
                    .map(McpCallContext::asAgent)
                    .ifPresent(c -> values.put(CALLER, c));
            values.put(CORRELATION_ID, CorrelationIds.current());
            return McpTransportContext.create(values);
        };
    }

    /** A context for calling tools directly (tests, in-process clients). */
    public static McpTransportContext of(Caller caller, String correlationId) {
        Map<String, Object> values = new HashMap<>();
        if (caller != null) {
            values.put(CALLER, asAgent(caller));
        }
        values.put(CORRELATION_ID, correlationId);
        return McpTransportContext.create(values);
    }

    static Optional<Caller> caller(McpTransportContext context) {
        return context != null && context.get(CALLER) instanceof Caller c ? Optional.of(c) : Optional.empty();
    }

    static String correlationId(McpTransportContext context) {
        return context != null && context.get(CORRELATION_ID) instanceof String id ? id : CorrelationIds.current();
    }

    static Caller asAgent(Caller caller) {
        return caller.type() == ActorType.AGENT
                ? caller
                : new Caller(caller.tenantId(), caller.userId(), ActorType.AGENT, caller.clientId(), caller.scopes());
    }
}

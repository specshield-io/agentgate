package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.specshield.agentgate.application.AgentAccessService;
import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.application.Callers;
import com.specshield.agentgate.application.IdempotencyService;
import com.specshield.agentgate.application.NotFoundException;
import com.specshield.agentgate.application.StaleVersionException;
import com.specshield.agentgate.application.StoredResponse;
import com.specshield.agentgate.application.UnknownCallerException;
import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.IllegalTransitionException;
import com.specshield.agentgate.domain.InvalidInputException;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Role;
import com.specshield.agentgate.domain.TicketClosedException;
import com.specshield.agentgate.domain.TicketCommand;
import com.specshield.agentgate.domain.TicketStatus;
import io.modelcontextprotocol.spec.McpSchema;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

/**
 * The guard sequence every MCP tool call goes through (ADR 0006), without a server: caller, kill switch, rate limit,
 * scope, arguments, idempotency, handler, then the agent audit row and the anomaly signal. McpToolsIT checks the same
 * against the real application; this test pins each step and its order for mutation testing (AG-N02).
 */
class ToolExecutorTest {

    static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID USER = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final String CLIENT = "client-x";
    static final Instant T0 = Instant.parse("2026-12-07T10:00:00Z");

    final JsonMapper json = JsonMapper.builder().build();
    final Callers callers = mock(Callers.class);
    final IdempotencyService idempotency = mock(IdempotencyService.class);
    final AgentAccessService access = mock(AgentAccessService.class);
    final AgentRateLimiter limiter = mock(AgentRateLimiter.class);
    final SuspiciousActivityMonitor anomalies = mock(SuspiciousActivityMonitor.class);
    final AgentAuditLog audit = mock(AgentAuditLog.class);
    final Clock clock = mock(Clock.class);
    final AtomicInteger handled = new AtomicInteger();
    final Actor actor = Actor.agent(TENANT, USER, Role.STAFF, CLIENT, Set.of("tickets:read"));

    ToolExecutor executor;

    static final Map<String, Object> SCHEMA = Map.of(
            "type",
            "object",
            "additionalProperties",
            false,
            "required",
            List.of("ticket_number"),
            "properties",
            Map.of("ticket_number", Map.of("type", "string"), "idempotency_key", Map.of("type", "string")));

    @BeforeEach
    void setUp() {
        executor = new ToolExecutor(callers, idempotency, access, limiter, anomalies, audit, clock, json);
        when(clock.instant()).thenReturn(T0, T0.plusMillis(42));
        when(access.enabled(TENANT)).thenReturn(true);
        when(callers.actorFor(any())).thenReturn(actor);
    }

    AgentTool tool(String scope, boolean readOnly, boolean idempotent, AgentTool.Handler handler) {
        McpSchema.ToolAnnotations annotations =
                McpSchema.ToolAnnotations.builder().readOnlyHint(readOnly).build();
        return new AgentTool(
                "get_thing", "Get a thing", "Gets a thing.", scope, SCHEMA, Map.of(), annotations, idempotent, handler);
    }

    AgentTool.Handler ok() {
        return (a, args) -> {
            handled.incrementAndGet();
            return new AgentTool.Output(Map.of("ticket_number", args.get("ticket_number")), "Found it.");
        };
    }

    McpSchema.CallToolResult call(AgentTool tool, Caller caller, Map<String, Object> args) {
        return executor.call(
                tool, new ArgumentValidator(tool.inputSchema(), json), McpCallContext.of(caller, "corr-1"), args);
    }

    static Caller caller(String clientId, String... scopes) {
        return new Caller(TENANT, USER, ActorType.AGENT, clientId, Set.of(scopes));
    }

    static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }

    AgentCall audited() {
        ArgumentCaptor<AgentCall> row = ArgumentCaptor.forClass(AgentCall.class);
        verify(audit).record(row.capture());
        return row.getValue();
    }

    @Test
    @DisplayName(
            "success: the handler's output, one audit row with hash, redacted arguments, latency and correlation id")
    void success() {
        McpSchema.CallToolResult result = call(
                tool("tickets:read", true, false, ok()),
                caller(CLIENT, "tickets:read"),
                Map.of("ticket_number", "FS-1001"));

        assertThat(result.isError()).isFalse();
        assertThat(text(result)).isEqualTo("Found it.");
        assertThat(result.structuredContent()).isEqualTo(Map.of("ticket_number", "FS-1001"));
        verify(limiter).acquire(any(), eq(false));
        AgentCall row = audited();
        assertThat(row.tenantId()).isEqualTo(TENANT);
        assertThat(row.subject()).isEqualTo(USER);
        assertThat(row.clientId()).isEqualTo(CLIENT);
        assertThat(row.tool()).isEqualTo("get_thing");
        assertThat(row.at()).isEqualTo(T0);
        assertThat(row.latencyMs()).isEqualTo(42);
        assertThat(row.resultStatus()).isEqualTo("ok");
        assertThat(row.correlationId()).isEqualTo("corr-1");
        assertThat(row.argsSha256())
                .hasSize(64)
                .isEqualTo(ArgumentRedaction.sha256(Map.of("ticket_number", "FS-1001"), json));
        assertThat(row.argsRedactedJson()).contains("FS-1001");
        verifyNoInteractions(anomalies);
    }

    @Test
    @DisplayName("no tenant caller: forbidden, nothing runs, no audit row (there is no tenant to write it for)")
    void noCaller() {
        McpSchema.CallToolResult result = call(tool("tickets:read", true, false, ok()), null, null);
        assertThat(result.isError()).isTrue();
        assertThat(text(result)).startsWith("forbidden: ");
        assertThat(handled).hasValue(0);
        verifyNoInteractions(access, limiter, audit, anomalies);
    }

    @Test
    @DisplayName("kill switch off: disabled, before the rate limiter and the scope check; audited and observed")
    void killSwitch() {
        when(access.enabled(TENANT)).thenReturn(false);
        McpSchema.CallToolResult result =
                call(tool("tickets:assign", false, false, ok()), caller(CLIENT), Map.of("ticket_number", "FS-1"));
        assertThat(text(result)).startsWith("disabled: AI agent access is switched off");
        assertThat(handled).hasValue(0);
        verifyNoInteractions(limiter);
        verify(anomalies).observe(CLIENT, ToolError.Kind.DISABLED);
        assertThat(audited().resultStatus()).isEqualTo("disabled");
    }

    @Test
    @DisplayName("rate limit before the scope check; write tools count as writes")
    void rateLimitFirst() {
        doThrow(new ToolError(ToolError.Kind.RATE_LIMITED, "Too many calls; retry after 3 s."))
                .when(limiter)
                .acquire(any(), anyBoolean());
        McpSchema.CallToolResult result =
                call(tool("tickets:assign", false, false, ok()), caller(CLIENT), Map.of("ticket_number", "FS-1"));
        assertThat(text(result)).isEqualTo("rate_limited: Too many calls; retry after 3 s.");
        verify(limiter).acquire(any(), eq(true));
        assertThat(audited().resultStatus()).isEqualTo("rate_limited");
    }

    @Test
    @DisplayName("missing scope: insufficient_scope naming the scope and the tool; the handler never runs")
    void scope() {
        McpSchema.CallToolResult result = call(
                tool("tickets:assign", false, false, ok()),
                caller(CLIENT, "tickets:read"),
                Map.of("ticket_number", "FS-1"));
        assertThat(text(result))
                .isEqualTo("insufficient_scope: The token lacks the scope tickets:assign that get_thing needs.");
        assertThat(handled).hasValue(0);
        verify(anomalies).observe(CLIENT, ToolError.Kind.INSUFFICIENT_SCOPE);
    }

    @Test
    @DisplayName("arguments against the schema after the scope; a caller unknown to the directory is forbidden")
    void validationAndUnknownCaller() {
        McpSchema.CallToolResult invalid =
                call(tool("tickets:read", true, false, ok()), caller(CLIENT, "tickets:read"), Map.of("other", 1));
        assertThat(text(invalid)).startsWith("validation: ");
        assertThat(handled).hasValue(0);

        when(callers.actorFor(any())).thenThrow(new UnknownCallerException());
        McpSchema.CallToolResult unknown = call(
                tool("tickets:read", true, false, ok()), caller(null, "tickets:read"), Map.of("ticket_number", "FS-1"));
        assertThat(text(unknown)).isEqualTo("forbidden: This token does not act for a known user of a tenant.");
    }

    static Stream<Arguments> domainFailures() {
        return Stream.of(
                Arguments.of(new InvalidInputException("title is too long"), "validation: title is too long."),
                Arguments.of(new NotFoundException("ticket"), "not_found: No such ticket is visible to you."),
                Arguments.of(new NotPermittedException("approve completion"), "forbidden: "),
                Arguments.of(
                        new IllegalTransitionException(TicketStatus.CLOSED, TicketCommand.values()[0]),
                        "invalid_state: "),
                Arguments.of(new TicketClosedException(), "invalid_state: The ticket is closed or cancelled."),
                Arguments.of(
                        new StaleVersionException(),
                        "conflict: The ticket changed meanwhile; read it again and retry."),
                Arguments.of(
                        new IllegalStateException("secret detail"),
                        "internal_error: Unexpected error. Correlation id: corr-1."));
    }

    @ParameterizedTest
    @MethodSource("domainFailures")
    @DisplayName("domain and application failures become isError results; unexpected ones reveal no details")
    void domainFailuresMapped(RuntimeException failure, String expected) {
        AgentTool failing = tool("tickets:read", true, false, (a, args) -> {
            throw failure;
        });
        McpSchema.CallToolResult result =
                call(failing, caller(CLIENT, "tickets:read"), Map.of("ticket_number", "FS-1"));
        assertThat(result.isError()).isTrue();
        assertThat(text(result)).startsWith(expected).doesNotContain("secret detail");
        if (failure instanceof NotPermittedException) {
            assertThat(text(result)).matches("forbidden: [A-Z].*\\.");
        }
    }

    @Test
    @DisplayName("idempotent tools: the hash leaves out the key; a first call completes, a failure abandons the key")
    void idempotentProceed() {
        when(idempotency.requestHash(eq("MCP"), eq("tools/get_thing"), any())).thenReturn("h");
        when(idempotency.begin(any(), eq("key-12345"), eq("h"))).thenReturn(new IdempotencyService.Decision.Proceed());
        Map<String, Object> args = Map.of("ticket_number", "FS-1", "idempotency_key", "key-12345");

        McpSchema.CallToolResult result =
                call(tool("tickets:write", false, true, ok()), caller(CLIENT, "tickets:write"), args);

        assertThat(result.isError()).isFalse();
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(idempotency).requestHash(eq("MCP"), eq("tools/get_thing"), body.capture());
        assertThat(new String(body.getValue())).contains("FS-1").doesNotContain("key-12345");
        ArgumentCaptor<StoredResponse> stored = ArgumentCaptor.forClass(StoredResponse.class);
        verify(idempotency).complete(any(), eq("key-12345"), stored.capture());
        assertThat(stored.getValue().status()).isEqualTo(200);
        assertThat(new String(stored.getValue().body())).contains("Found it.");

        AgentTool failing = tool("tickets:write", false, true, (a, x) -> {
            throw new StaleVersionException();
        });
        McpSchema.CallToolResult failed = call(failing, caller(CLIENT, "tickets:write"), args);
        assertThat(text(failed)).startsWith("conflict: ");
        verify(idempotency).abandon(any(), eq("key-12345"));
    }

    @Test
    @DisplayName("idempotent tools: a replay returns the stored output marked replayed; reuse and in-progress conflict")
    void idempotentReplayAndConflicts() {
        Map<String, Object> args = Map.of("ticket_number", "FS-1", "idempotency_key", "key-12345");
        byte[] storedOutput =
                json.writeValueAsBytes(new AgentTool.Output(Map.of("ticket_number", "FS-1"), "Created FS-1."));
        when(idempotency.requestHash(anyString(), anyString(), any())).thenReturn("h");
        when(idempotency.begin(any(), anyString(), anyString()))
                .thenReturn(new IdempotencyService.Decision.Replay(
                        new StoredResponse(200, storedOutput, "application/json", null)))
                .thenReturn(new IdempotencyService.Decision.KeyReused())
                .thenReturn(new IdempotencyService.Decision.InProgress());
        AgentTool create = tool("tickets:write", false, true, ok());

        McpSchema.CallToolResult replay = call(create, caller(CLIENT, "tickets:write"), args);
        assertThat(replay.isError()).isFalse();
        assertThat(text(replay)).isEqualTo("Created FS-1. (replayed: same idempotency_key)");
        assertThat(replay.structuredContent()).isEqualTo(Map.of("ticket_number", "FS-1", "replayed", true));
        assertThat(handled).hasValue(0);

        assertThat(text(call(create, caller(CLIENT, "tickets:write"), args)))
                .startsWith("conflict: idempotency_key was already used with different arguments");
        assertThat(text(call(create, caller(CLIENT, "tickets:write"), args)))
                .startsWith("conflict: A call with this idempotency_key is still in progress");
        verify(idempotency, never()).complete(any(), any(), any());
    }

    @Test
    @DisplayName("a failing audit write never changes the agent's result; a token without client id is 'unknown'")
    void auditFailureIsContained() {
        doThrow(new IllegalStateException("database down")).when(audit).record(any());
        Map<String, Object> args = new HashMap<>();
        args.put("ticket_number", "FS-1");
        McpSchema.CallToolResult result =
                call(tool("tickets:read", true, false, ok()), caller(null, "tickets:read"), args);
        assertThat(result.isError()).isFalse();
        assertThat(audited().clientId()).isEqualTo(ToolExecutor.UNKNOWN_CLIENT);
    }

    @Test
    @DisplayName("the MCP specification of a tool carries its name and runs the same guard sequence")
    void specification() {
        var spec = executor.specification(tool("tickets:read", true, false, ok()));
        assertThat(spec.tool().name()).isEqualTo("get_thing");
        McpSchema.CallToolResult result = spec.callHandler()
                .apply(
                        McpCallContext.of(caller(CLIENT, "tickets:read"), "corr-2"),
                        new McpSchema.CallToolRequest("get_thing", Map.of("ticket_number", "FS-1")));
        assertThat(result.isError()).isFalse();
    }
}

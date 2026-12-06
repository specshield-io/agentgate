package com.specshield.agentgate.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One MCP tool call, as the agent audit records it. Arguments appear only as a SHA-256 and a redacted JSON copy.
 *
 * @param subject the user the agent acted for
 * @param resultStatus {@code ok} or the error kind ({@code validation}, {@code rate_limited}, ...)
 */
public record AgentCall(
        UUID tenantId,
        Instant at,
        String clientId,
        UUID subject,
        String tool,
        String argsSha256,
        String argsRedactedJson,
        String resultStatus,
        long latencyMs,
        String correlationId) {

    public AgentCall {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(argsSha256, "argsSha256");
        Objects.requireNonNull(argsRedactedJson, "argsRedactedJson");
        Objects.requireNonNull(resultStatus, "resultStatus");
        Objects.requireNonNull(correlationId, "correlationId");
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must not be negative");
        }
    }
}

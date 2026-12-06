package com.specshield.agentgate.evals;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * What one playground run did, from its Server-Sent Events: the MCP tool calls in order (from the mcp_tool_use and
 * mcp_tool_result blocks the backend relays), the final answer, the model and the estimated cost.
 */
public record Trace(
        List<ToolCall> calls,
        String answer,
        String model,
        String stopReason,
        BigDecimal costUsd,
        String error,
        String refusal) {

    /** One MCP tool call. {@code isError} is null when no result arrived. */
    public record ToolCall(String id, String tool, Map<String, Object> args, Boolean isError) {

        boolean succeeded() {
            return Boolean.FALSE.equals(isError);
        }
    }

    public Trace {
        calls = List.copyOf(calls);
        answer = answer == null ? "" : answer;
    }
}

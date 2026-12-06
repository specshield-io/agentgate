package com.specshield.agentgate.playground;

/**
 * What the playground streams to the browser, one Server-Sent Event each, named by {@link #event()}. Tool inputs,
 * results and text can hold ticket text, which is untrusted: the portal renders it as text only and it is never logged.
 */
sealed interface TraceEvent {

    /** The SSE event name. */
    String event();

    /** The run started: the model and the visitor's task (a canned task id, or "custom"). */
    record Started(String model, String task) implements TraceEvent {
        public String event() {
            return "run";
        }
    }

    /** An mcp_tool_use block: the tool Claude called through the MCP connector, with its arguments. */
    record ToolUse(String id, String name, String server, Object input) implements TraceEvent {
        public String event() {
            return "tool_use";
        }
    }

    /** An mcp_tool_result block: the start of the result text and whether the tool reported an error. */
    record ToolResult(String toolUseId, boolean isError, String summary, boolean truncated) implements TraceEvent {
        public String event() {
            return "tool_result";
        }
    }

    /** A piece of Claude's text; pieces with the same block index form one text block. */
    record Text(long index, String delta) implements TraceEvent {
        public String event() {
            return "text";
        }
    }

    /** A fallback block: a declined request was re-run on another model server side. */
    record Fallback(String from, String to) implements TraceEvent {
        public String event() {
            return "fallback";
        }
    }

    /** stop_reason "refusal": Claude declined (after any fallback). A friendly message, never a crash. */
    record Refusal(String message, String category) implements TraceEvent {
        public String event() {
            return "refusal";
        }
    }

    /** The run failed: a friendly message only, never an exception text or status line from upstream. */
    record Failure(String message, String code) implements TraceEvent {
        public String event() {
            return "error";
        }
    }

    /**
     * Always last: why the run ended, the tokens used and the estimated cost (list prices, not a bill). On a timeout
     * the usage is not known yet (the call is still ending in the background): usage and cost are null.
     */
    record Done(String stopReason, String model, Usage usage, String estimatedCostUsd, boolean costIsEstimate)
            implements TraceEvent {
        public String event() {
            return "done";
        }
    }

    record Usage(long inputTokens, long outputTokens, long cacheWriteTokens, long cacheReadTokens) {}
}

package com.specshield.agentgate.playground;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Builds Messages API event streams (the wire format the SDK parses) for the stub. Synthetic content only. */
final class Streams {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final List<String> events = new ArrayList<>();
    private int index;

    static Streams message(String model, long inputTokens) {
        Streams s = new Streams();
        s.add(
                "message_start",
                Map.of(
                        "type",
                        "message_start",
                        "message",
                        Map.of(
                                "id",
                                "msg_test",
                                "type",
                                "message",
                                "role",
                                "assistant",
                                "model",
                                model,
                                "content",
                                List.of(),
                                "usage",
                                Map.of("input_tokens", inputTokens, "output_tokens", 1))));
        return s;
    }

    Streams text(String... pieces) {
        int i = index++;
        add(
                "content_block_start",
                Map.of("type", "content_block_start", "index", i, "content_block", Map.of("type", "text", "text", "")));
        for (String piece : pieces) {
            add(
                    "content_block_delta",
                    Map.of(
                            "type",
                            "content_block_delta",
                            "index",
                            i,
                            "delta",
                            Map.of("type", "text_delta", "text", piece)));
        }
        return stop(i);
    }

    Streams toolUse(String id, String name, String... jsonPieces) {
        int i = index++;
        add(
                "content_block_start",
                Map.of(
                        "type",
                        "content_block_start",
                        "index",
                        i,
                        "content_block",
                        Map.of(
                                "type",
                                "mcp_tool_use",
                                "id",
                                id,
                                "name",
                                name,
                                "server_name",
                                "agentgate",
                                "input",
                                Map.of())));
        for (String piece : jsonPieces) {
            add(
                    "content_block_delta",
                    Map.of(
                            "type",
                            "content_block_delta",
                            "index",
                            i,
                            "delta",
                            Map.of("type", "input_json_delta", "partial_json", piece)));
        }
        return stop(i);
    }

    Streams toolResult(String toolUseId, boolean isError, Object content) {
        int i = index++;
        add(
                "content_block_start",
                Map.of(
                        "type",
                        "content_block_start",
                        "index",
                        i,
                        "content_block",
                        Map.of(
                                "type",
                                "mcp_tool_result",
                                "tool_use_id",
                                toolUseId,
                                "is_error",
                                isError,
                                "content",
                                content)));
        return stop(i);
    }

    Streams fallback(String from, String to) {
        int i = index++;
        add(
                "content_block_start",
                Map.of(
                        "type",
                        "content_block_start",
                        "index",
                        i,
                        "content_block",
                        Map.of("type", "fallback", "from", Map.of("model", from), "to", Map.of("model", to))));
        return stop(i);
    }

    String end(String stopReason, long outputTokens) {
        return end(stopReason, Map.of("output_tokens", outputTokens));
    }

    String end(String stopReason, Map<String, Object> usage) {
        add(
                "message_delta",
                Map.of(
                        "type",
                        "message_delta",
                        "delta",
                        java.util.Collections.singletonMap("stop_reason", stopReason),
                        "usage",
                        usage));
        add("message_stop", Map.of("type", "message_stop"));
        return String.join("", events);
    }

    /** An error event in the middle of a stream (the API sends these after a 200, e.g. overloaded). */
    String midStreamError() {
        add("error", Map.of("type", "error", "error", Map.of("type", "overloaded_error", "message", "stubbed")));
        return String.join("", events);
    }

    private Streams stop(int i) {
        add("content_block_stop", Map.of("type", "content_block_stop", "index", i));
        return this;
    }

    private void add(String name, Object data) {
        events.add("event: " + name + "\ndata: " + JSON.writeValueAsString(data) + "\n\n");
    }
}

package com.specshield.agentgate.evals;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs one task through the playground backend, exactly as the portal does: {@code POST /api/v1/playground/runs} with
 * the visitor's text and a Turnstile token, then reads the Server-Sent Events until {@code done}.
 */
public final class PlaygroundClient {

    /** Cloudflare's dummy token, accepted by the Turnstile test secret the eval stack runs with. */
    static final String TEST_TURNSTILE_TOKEN = "XXXX.DUMMY.TOKEN.XXXX";

    /** The problem type of a run refused because the daily budget is spent (ProblemTypes.PLAYGROUND_RESTING). */
    static final String RESTING = "playground-resting";

    private final HttpClient http;
    private final URI runs;
    private final Duration timeout;
    private final JsonMapper json = JsonMapper.builder().build();

    public PlaygroundClient(URI baseUrl, Duration timeout) {
        this.http = HttpClient.newBuilder()
                // HTTP/1.1: no h2c upgrade attempt on a POST with a body; the event stream needs nothing more.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.runs = baseUrl.resolve("/api/v1/playground/runs");
        this.timeout = timeout;
    }

    /** The outcome of one run: a trace, or the backend's refusal before the stream opened. */
    public sealed interface Outcome {}

    public record Ran(Trace trace) implements Outcome {}

    /** A problem+json refusal. {@code type} is the last segment of the problem type, e.g. playground-resting. */
    public record Refused(int status, String type, String detail) implements Outcome {

        boolean budgetSpent() {
            return status == 429 && RESTING.equals(type);
        }
    }

    public Outcome run(String text) throws IOException, InterruptedException {
        String body = json.writeValueAsString(Map.of("text", text, "turnstileToken", TEST_TURNSTILE_TOKEN));
        HttpRequest request = HttpRequest.newBuilder(runs)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        if (response.statusCode() != 200) {
            String problem = String.join("\n", response.body().toList());
            return refused(response.statusCode(), problem);
        }
        try (Stream<String> lines = response.body()) {
            return new Ran(read(lines.toList()));
        }
    }

    private Refused refused(int status, String problem) {
        try {
            JsonNode node = json.readTree(problem);
            String type = node.path("type").asString("");
            return new Refused(
                    status, type.replaceAll(".*[:/]", ""), node.path("detail").asString(""));
        } catch (RuntimeException e) {
            return new Refused(status, "", "HTTP " + status);
        }
    }

    /** Folds the event stream into a trace. Text after the last tool event is the answer, as the portal shows it. */
    Trace read(List<String> lines) {
        List<Trace.ToolCall> calls = new ArrayList<>();
        Map<String, Integer> byId = new LinkedHashMap<>();
        StringBuilder sinceLastTool = new StringBuilder();
        String model = null;
        String stopReason = null;
        BigDecimal cost = null;
        String error = null;
        String refusal = null;
        boolean done = false;
        for (SseEvent event : SseEvent.parse(lines)) {
            JsonNode data = json.readTree(event.data());
            switch (event.name()) {
                case "run" -> model = data.path("model").asString(null);
                case "text" -> sinceLastTool.append(data.path("delta").asString(""));
                case "tool_use" -> {
                    sinceLastTool.setLength(0);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> args = json.convertValue(data.path("input"), Map.class);
                    byId.put(data.path("id").asString(""), calls.size());
                    calls.add(new Trace.ToolCall(
                            data.path("id").asString(""),
                            data.path("name").asString(""),
                            args == null ? Map.of() : args,
                            null));
                }
                case "tool_result" -> {
                    sinceLastTool.setLength(0);
                    Integer i = byId.get(data.path("toolUseId").asString(""));
                    if (i != null) {
                        Trace.ToolCall c = calls.get(i);
                        calls.set(
                                i,
                                new Trace.ToolCall(
                                        c.id(),
                                        c.tool(),
                                        c.args(),
                                        data.path("isError").asBoolean(false)));
                    }
                }
                case "refusal" -> refusal = data.path("message").asString("");
                case "error" -> error = data.path("code").asString("error");
                case "done" -> {
                    done = true;
                    stopReason = data.path("stopReason").asString(null);
                    model = data.path("model").asString(model);
                    String c = data.path("estimatedCostUsd").asString(null);
                    cost = c == null ? null : new BigDecimal(c);
                }
                default -> {
                    // fallback and future events: not scored
                }
            }
        }
        if (!done && error == null) {
            error = "stream_ended_without_done";
        }
        return new Trace(calls, sinceLastTool.toString().trim(), model, stopReason, cost, error, refusal);
    }

    /** One Server-Sent Event. */
    record SseEvent(String name, String data) {

        static List<SseEvent> parse(List<String> lines) {
            List<SseEvent> events = new ArrayList<>();
            String name = "message";
            List<String> data = new ArrayList<>();
            for (String raw : lines) {
                String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
                if (line.isEmpty()) {
                    if (!data.isEmpty()) {
                        events.add(new SseEvent(name, String.join("\n", data)));
                    }
                    name = "message";
                    data = new ArrayList<>();
                    continue;
                }
                if (line.startsWith(":")) {
                    continue;
                }
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1);
                if (value.startsWith(" ")) {
                    value = value.substring(1);
                }
                if (field.equals("event")) {
                    name = value;
                } else if (field.equals("data")) {
                    data.add(value);
                }
            }
            if (!data.isEmpty()) {
                events.add(new SseEvent(name, String.join("\n", data)));
            }
            return events;
        }
    }
}

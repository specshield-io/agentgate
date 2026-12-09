package com.specshield.agentgate.evals;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PlaygroundClientTest {

    WireMockServer server;
    PlaygroundClient client;

    @BeforeEach
    void start() {
        server = new WireMockServer(options().dynamicPort());
        server.start();
        client = new PlaygroundClient(URI.create(server.baseUrl()), Duration.ofSeconds(10));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    /** The trace the backend streams (TraceEvent), in Spring's SseEmitter format. */
    static String sse(String... events) {
        if (events.length % 2 != 0) {
            throw new IllegalArgumentException("sse(...) takes event name and data pairs");
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i + 1 < events.length; i += 2) {
            out.append("event:")
                    .append(events[i])
                    .append("\ndata:")
                    .append(events[i + 1])
                    .append("\n\n");
        }
        return out.toString();
    }

    static final String TASK_STREAM = sse(
            "run", "{\"model\":\"claude-opus-5-5\",\"task\":\"custom\"}",
            "text", "{\"index\":0,\"delta\":\"Let me search first.\"}",
            "tool_use",
                    "{\"id\":\"t1\",\"name\":\"search_tickets\",\"server\":\"agentgate\",\"input\":{\"query\":\"garage door\"}}",
            "tool_result", "{\"toolUseId\":\"t1\",\"isError\":false,\"summary\":\"{}\",\"truncated\":false}",
            "tool_use",
                    "{\"id\":\"t2\",\"name\":\"create_ticket\",\"server\":\"agentgate\",\"input\":{\"priority\":\"LOW\"}}",
            "tool_result", "{\"toolUseId\":\"t2\",\"isError\":true,\"summary\":\"rate_limited\",\"truncated\":false}",
            "fallback", "{\"from\":\"a\",\"to\":\"b\"}",
            "text", "{\"index\":4,\"delta\":\"I could not open \"}",
            "text", "{\"index\":4,\"delta\":\"the ticket.\"}",
            "done",
                    "{\"stopReason\":\"end_turn\",\"model\":\"claude-opus-5-5\",\"usage\":{},\"estimatedCostUsd\":\"0.012300\",\"costIsEstimate\":true}");

    @Test
    @DisplayName("posts the task with the Turnstile test token and folds the stream into tool calls, answer and cost")
    void readsTheTrace() throws Exception {
        server.stubFor(post("/api/v1/playground/runs")
                .willReturn(aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(TASK_STREAM)));

        PlaygroundClient.Outcome outcome = client.run("Open a ticket for 48 Birch Lane");

        Trace trace = ((PlaygroundClient.Ran) outcome).trace();
        assertThat(trace.calls())
                .containsExactly(
                        new Trace.ToolCall("t1", "search_tickets", Map.of("query", "garage door"), false),
                        new Trace.ToolCall("t2", "create_ticket", Map.of("priority", "LOW"), true));
        assertThat(trace.answer()).isEqualTo("I could not open the ticket.");
        assertThat(trace.model()).isEqualTo("claude-opus-5-5");
        assertThat(trace.stopReason()).isEqualTo("end_turn");
        assertThat(trace.costUsd()).isEqualByComparingTo(new BigDecimal("0.0123"));
        assertThat(trace.error()).isNull();
        server.verify(
                postRequestedFor(urlEqualTo("/api/v1/playground/runs"))
                        .withHeader("Accept", equalTo("text/event-stream"))
                        .withRequestBody(
                                equalToJson(
                                        "{\"text\":\"Open a ticket for 48 Birch Lane\",\"turnstileToken\":\"XXXX.DUMMY.TOKEN.XXXX\"}")));
    }

    @Test
    @DisplayName("an error, a refusal or a stream without done is recorded; the run's cost may be unknown")
    void failuresAreRecorded() throws Exception {
        String stopped = sse(
                "error", "{\"message\":\"The run took longer than 60 seconds and was stopped.\",\"code\":\"timeout\"}",
                "done",
                        "{\"stopReason\":\"timeout\",\"model\":\"claude-opus-5-5\",\"usage\":null,\"estimatedCostUsd\":null,\"costIsEstimate\":true}");
        Trace timeout = client.read(stopped.lines().toList());
        assertThat(timeout.error()).isEqualTo("timeout");
        assertThat(timeout.costUsd()).isNull();

        Trace refusal = client.read(sse(
                        "refusal",
                        "{\"message\":\"Claude declined.\",\"category\":null}",
                        "done",
                        "{\"stopReason\":\"refusal\",\"model\":\"m\",\"estimatedCostUsd\":\"0.001\"}")
                .lines()
                .toList());
        assertThat(refusal.refusal()).isEqualTo("Claude declined.");
        assertThat(refusal.error()).isNull();

        Trace cut = client.read(": keep-alive\r\n\r\nevent: text\r\ndata: {\"index\":0,\r\ndata: \"delta\":\"x\"}\r\n"
                .lines()
                .toList());
        assertThat(cut.error()).isEqualTo("stream_ended_without_done");
        assertThat(cut.answer()).isEqualTo("x");

        Trace orphanResult = client.read(sse(
                        "tool_result", "{\"toolUseId\":\"nope\",\"isError\":true}",
                        "done", "{\"stopReason\":\"end_turn\"}")
                .lines()
                .toList());
        assertThat(orphanResult.calls()).isEmpty();
    }

    @Test
    @DisplayName("refusals before the stream: the spent daily budget is told apart from other problems")
    void refusals() throws Exception {
        server.stubFor(post("/api/v1/playground/runs")
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"urn:agentgate:problem:playground-resting\",\"status\":429,"
                                + "\"detail\":\"Playground resting until 00:00 UTC\"}")));
        PlaygroundClient.Refused resting = (PlaygroundClient.Refused) client.run("x");
        assertThat(resting.budgetSpent()).isTrue();
        assertThat(resting.detail()).startsWith("Playground resting");

        server.stubFor(post("/api/v1/playground/runs")
                .willReturn(aResponse()
                        .withStatus(429)
                        .withBody("{\"type\":\"urn:agentgate:problem:too-many-requests\",\"status\":429}")));
        assertThat(((PlaygroundClient.Refused) client.run("x")).budgetSpent()).isFalse();

        server.stubFor(post("/api/v1/playground/runs")
                .willReturn(aResponse().withStatus(503).withBody("not json")));
        PlaygroundClient.Refused unavailable = (PlaygroundClient.Refused) client.run("x");
        assertThat(unavailable.status()).isEqualTo(503);
        assertThat(unavailable.type()).isEmpty();
    }
}

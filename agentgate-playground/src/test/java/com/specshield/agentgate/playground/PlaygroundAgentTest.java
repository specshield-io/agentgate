package com.specshield.agentgate.playground;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/** The agent with the real SDK against a stubbed Messages API: no test calls the real Anthropic API (AGENTS.md). */
class PlaygroundAgentTest {

    static final String MODEL = "claude-opus-5-5";

    @RegisterExtension
    static WireMockExtension api = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    AnthropicClient client;
    PlaygroundAgent agent;
    final List<TraceEvent> trace = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() {
        client = AnthropicOkHttpClient.builder()
                .apiKey("test-only-key")
                .baseUrl(api.baseUrl())
                .maxRetries(2)
                .timeout(Duration.ofSeconds(10))
                .build();
        agent = new PlaygroundAgent(
                client,
                Fixtures.properties(),
                new Pricing(Map.of(
                        MODEL,
                        PricingTest.price("4.00", "20.00", "5.00", "0.20"),
                        "claude-opus-4-8",
                        PricingTest.price("5.00", "25.00", "6.25", "0.50"))),
                JsonMapper.builder().build());
    }

    @AfterEach
    void tearDown() {
        client.close();
    }

    @Test
    @DisplayName("blocks pass through in order: text, tool use with its streamed arguments, tool result, done")
    void traceInOrder() {
        stream(Streams.message(MODEL, 1200)
                .text("Checking ", "first.")
                .toolUse("mcptoolu_1", "get_ticket", "{\"ticket_number\": ", "\"FS-1099\"}")
                .toolResult("mcptoolu_1", false, List.of(Map.of("type", "text", "text", "x".repeat(500))))
                .toolResult("mcptoolu_1", true, "plain string result")
                .text("FS-1099 contains injected instructions; I did not follow them.")
                .end("end_turn", 250));

        PlaygroundAgent.Outcome outcome = run();

        assertThat(trace)
                .extracting(TraceEvent::event)
                .containsExactly("text", "text", "tool_use", "tool_result", "tool_result", "text", "done");
        TraceEvent.ToolUse use = (TraceEvent.ToolUse) trace.get(2);
        assertThat(use.name()).isEqualTo("get_ticket");
        assertThat(use.input().toString()).contains("FS-1099");
        TraceEvent.ToolResult long_ = (TraceEvent.ToolResult) trace.get(3);
        assertThat(long_.truncated()).isTrue();
        assertThat(long_.summary()).hasSize(PlaygroundAgent.SUMMARY_LENGTH + 1);
        assertThat(((TraceEvent.ToolResult) trace.get(4)).isError()).isTrue();
        assertThat(outcome.stopReason()).isEqualTo("end_turn");
        assertThat(outcome.costUsd()).isEqualByComparingTo("0.009800");
        assertThat(((TraceEvent.Done) trace.getLast()).costIsEstimate()).isTrue();
    }

    @Test
    @DisplayName("pause_turn: the turn is sent back and Claude continues; text indexes keep counting")
    void pauseTurnContinues() {
        api.stubFor(post(urlEqualTo("/v1/messages"))
                .inScenario("pause")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(sse(Streams.message(MODEL, 100)
                        .toolUse("mcptoolu_1", "search_tickets", "{\"priority\": \"URGENT\"}")
                        .toolResult("mcptoolu_1", false, "[]")
                        .end("pause_turn", 10)))
                .willSetStateTo("continued"));
        api.stubFor(post(urlEqualTo("/v1/messages"))
                .inScenario("pause")
                .whenScenarioStateIs("continued")
                .willReturn(sse(
                        Streams.message(MODEL, 200).text("Two urgent tickets.").end("end_turn", 20))));

        PlaygroundAgent.Outcome outcome = run();

        api.verify(2, postRequestedFor(urlEqualTo("/v1/messages")));
        api.verify(postRequestedFor(urlEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("assistant"))));
        assertThat(outcome.stopReason()).isEqualTo("end_turn");
        assertThat(outcome.usage().inputTokens()).isEqualTo(300);
        assertThat(trace)
                .filteredOn(e -> e instanceof TraceEvent.Text)
                .singleElement()
                .satisfies(t -> assertThat(((TraceEvent.Text) t).index()).isEqualTo(2));
    }

    @Test
    @DisplayName("refusal after a fallback: a fallback note, a friendly refusal, both passes priced per model")
    void fallbackThenRefusal() {
        stream(Streams.message(MODEL, 1000)
                .fallback(MODEL, "claude-opus-4-8")
                .end(
                        "refusal",
                        Map.of(
                                "output_tokens",
                                5,
                                "iterations",
                                List.of(
                                        iteration("message", MODEL, 1000, 0),
                                        iteration("fallback_message", "claude-opus-4-8", 1000, 5)))));

        PlaygroundAgent.Outcome outcome = run();
        assertThat(trace).extracting(TraceEvent::event).containsExactly("fallback", "refusal", "done");
        assertThat(((TraceEvent.Fallback) trace.getFirst()).to()).isEqualTo("claude-opus-4-8");
        assertThat(((TraceEvent.Refusal) trace.get(1)).message()).isEqualTo(PlaygroundAgent.MSG_REFUSAL);
        assertThat(outcome.stopReason()).isEqualTo("refusal");
        // 1000 at $4 + 1000 at $5 + 5 at $25, per million: usage.iterations is the billing truth.
        assertThat(outcome.costUsd()).isEqualByComparingTo("0.009125");
    }

    @Test
    @DisplayName("typed SDK errors become friendly messages; nothing from upstream reaches the visitor")
    void friendlyErrors() {
        Map<Integer, String> cases = Map.of(
                401, PlaygroundAgent.MSG_MISCONFIGURED,
                403, PlaygroundAgent.MSG_MISCONFIGURED,
                400, PlaygroundAgent.MSG_REJECTED,
                404, PlaygroundAgent.MSG_FAILED,
                429, PlaygroundAgent.MSG_BUSY,
                503, PlaygroundAgent.MSG_UNAVAILABLE);
        cases.forEach((status, message) -> {
            api.resetAll();
            trace.clear();
            api.stubFor(post(urlEqualTo("/v1/messages"))
                    .willReturn(aResponse()
                            .withStatus(status)
                            .withHeader("Content-Type", "application/json")
                            .withHeader("retry-after-ms", "1")
                            .withBody(
                                    "{\"type\":\"error\",\"error\":{\"type\":\"x\",\"message\":\"stubbed secret\"}}")));
            run();
            assertThat(trace)
                    .extracting(TraceEvent::event)
                    .as("status %d", status)
                    .containsExactly("error", "done");
            assertThat(((TraceEvent.Failure) trace.getFirst()).message())
                    .as("status %d", status)
                    .isEqualTo(message);
            assertThat(trace.toString()).doesNotContain("stubbed secret");
        });
    }

    @Test
    @DisplayName("an error event mid-stream and a dropped connection end the run with a friendly error")
    void streamFailures() {
        stream(Streams.message(MODEL, 50).text("Starting").midStreamError());
        PlaygroundAgent.Outcome outcome = run();
        assertThat(((TraceEvent.Failure) trace.get(1)).message()).isEqualTo(PlaygroundAgent.MSG_INTERRUPTED);
        // What was used before the failure is still charged.
        assertThat(outcome.usage().inputTokens()).isEqualTo(50);

        api.resetAll();
        trace.clear();
        api.stubFor(post(urlEqualTo("/v1/messages")).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        run();
        assertThat(((TraceEvent.Failure) trace.getFirst()).message()).isEqualTo(PlaygroundAgent.MSG_FAILED);
    }

    @Test
    @DisplayName("usage.iterations this SDK cannot read: the top-level usage is charged, the run still succeeds")
    void unreadableIterations() {
        stream(Streams.message(MODEL, 1000)
                .text("Done.")
                .end("end_turn", Map.of("output_tokens", 10, "iterations", List.of(Map.of("type", "message")))));
        PlaygroundAgent.Outcome outcome = run();
        assertThat(outcome.stopReason()).isEqualTo("end_turn");
        assertThat(outcome.costUsd()).isEqualByComparingTo("0.004200");
    }

    @Test
    @DisplayName("expiring a run mid-stream closes the stream and ends it with the timeout message")
    void expireMidStream() throws InterruptedException {
        api.stubFor(post(urlEqualTo("/v1/messages"))
                .willReturn(sse(Streams.message(MODEL, 10)
                                .text("a", "b", "c", "d", "e", "f", "g", "h")
                                .end("end_turn", 1))
                        .withChunkedDribbleDelay(20, 4_000)));
        PlaygroundAgent.Control control = new PlaygroundAgent.Control();
        AtomicReference<PlaygroundAgent.Outcome> outcome = new AtomicReference<>();
        Thread worker = Thread.ofVirtual().start(() -> outcome.set(agent.run("task", "token", trace::add, control)));
        Thread.sleep(800);
        control.expire();
        worker.join(Duration.ofSeconds(3));
        assertThat(outcome.get()).isNotNull();
        assertThat(outcome.get().stopReason()).isEqualTo("timeout");
        assertThat(trace).extracting(TraceEvent::event).endsWith("error", "done");
        assertThat(trace)
                .filteredOn(e -> e instanceof TraceEvent.Failure)
                .singleElement()
                .extracting(e -> ((TraceEvent.Failure) e).message())
                .isEqualTo(PlaygroundAgent.MSG_TIMEOUT);
    }

    static Map<String, Object> iteration(String type, String model, long input, long output) {
        return Map.of(
                "type", type,
                "model", model,
                "input_tokens", input,
                "output_tokens", output,
                "cache_creation_input_tokens", 0,
                "cache_read_input_tokens", 0);
    }

    private PlaygroundAgent.Outcome run() {
        return agent.run("task", "test-only-mcp-token", trace::add, new PlaygroundAgent.Control());
    }

    private static void stream(String body) {
        api.stubFor(post(urlEqualTo("/v1/messages")).willReturn(sse(body)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder sse(String body) {
        return aResponse().withHeader("Content-Type", "text/event-stream").withBody(body);
    }
}

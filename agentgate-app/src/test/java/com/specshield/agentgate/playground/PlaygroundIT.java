package com.specshield.agentgate.playground;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.specshield.agentgate.PostgresContainerConfig;
import com.specshield.agentgate.TestTokens;
import com.specshield.agentgate.application.DemoData;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The playground BFF end to end (B7), with the Anthropic API, the token endpoint and Turnstile's siteverify stubbed by
 * WireMock: no test calls the real Anthropic API (AGENTS.md). The SDK reaches WireMock through its base URL setting.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "agentgate.playground.enabled=true",
            "agentgate.playground.api-key=test-only-anthropic-key",
            "agentgate.playground.mcp-url=https://agentgate.labs.specshield.example/mcp",
            "agentgate.playground.token.client-secret=test-only-playground-secret",
            "agentgate.playground.turnstile.secret=test-only-turnstile-secret",
            // High enough that this class never meets the per-visitor limit; PlaygroundLimitsIT checks the defaults.
            "agentgate.playground.limits.runs-per-hour=1000",
            "agentgate.playground.limits.runs-per-day=1000",
        })
@Import(PostgresContainerConfig.class)
class PlaygroundIT {

    static final TestTokens TOKENS = new TestTokens();
    static final String MCP_TOKEN = "test-only-minted-mcp-token";
    static final String PASS = "test-turnstile-token-pass";
    static final String RUNS = "/api/v1/playground/runs";

    @RegisterExtension
    static WireMockExtension authServer = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @RegisterExtension
    static WireMockExtension anthropic = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestTokens.register(registry, authServer::baseUrl);
        registry.add("agentgate.playground.base-url", anthropic::baseUrl);
        registry.add("agentgate.playground.token.uri", () -> authServer.baseUrl() + "/oauth2/token");
        registry.add("agentgate.playground.turnstile.verify-url", () -> authServer.baseUrl() + "/siteverify");
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    Clock clock;

    @Autowired
    JsonMapper json;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        jdbc.sql("DELETE FROM playground_spend").update();
        authServer.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
        authServer.stubFor(post(urlEqualTo("/oauth2/token"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"" + MCP_TOKEN
                                + "\",\"token_type\":\"Bearer\",\"expires_in\":599}")));
        authServer.stubFor(post(urlEqualTo("/siteverify"))
                .atPriority(10)
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}")));
        authServer.stubFor(post(urlEqualTo("/siteverify"))
                .atPriority(1)
                .withRequestBody(containing("response=" + PASS))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"success\":true,\"hostname\":\"localhost\"}")));
        anthropicStreams("anthropic-task1.sse");
    }

    @Test
    @DisplayName("AG-P01 the Messages API request: model, MCP server with a fresh token, mcp_toolset, beta headers")
    void messagesApiRequest() {
        Response response = run(Map.of("taskId", 1, "turnstileToken", PASS));
        response.then().statusCode(200).contentType(org.hamcrest.Matchers.startsWith("text/event-stream"));

        anthropic.verify(
                1,
                postRequestedFor(urlEqualTo("/v1/messages"))
                        // SDK 3.17 sends the configured key as a bearer credential (StaticAuthHeaders).
                        .withHeader("Authorization", equalTo("Bearer test-only-anthropic-key"))
                        .withHeader("anthropic-beta", containing("mcp-client-2025-11-20"))
                        .withHeader("anthropic-beta", containing("server-side-fallback-2026-07-01"))
                        .withRequestBody(matchingJsonPath("$.model", equalTo("claude-opus-5-5")))
                        .withRequestBody(matchingJsonPath("$.max_tokens", equalTo("4096")))
                        .withRequestBody(matchingJsonPath("$.stream", equalTo("true")))
                        .withRequestBody(matchingJsonPath("$.mcp_servers[0].type", equalTo("url")))
                        .withRequestBody(matchingJsonPath(
                                "$.mcp_servers[0].url", equalTo("https://agentgate.labs.specshield.example/mcp")))
                        .withRequestBody(matchingJsonPath("$.mcp_servers[0].name", equalTo("agentgate")))
                        .withRequestBody(matchingJsonPath("$.mcp_servers[0].authorization_token", equalTo(MCP_TOKEN)))
                        .withRequestBody(matchingJsonPath("$.tools[0].type", equalTo("mcp_toolset")))
                        .withRequestBody(matchingJsonPath("$.tools[0].mcp_server_name", equalTo("agentgate")))
                        .withRequestBody(matchingJsonPath("$.tool_choice.type", equalTo("auto")))
                        .withRequestBody(matchingJsonPath("$.thinking.type", equalTo("adaptive")))
                        .withRequestBody(matchingJsonPath("$.output_config.effort", equalTo("low")))
                        .withRequestBody(matchingJsonPath("$.fallbacks", equalTo("default")))
                        .withRequestBody(matchingJsonPath("$.system", containing("untrusted data")))
                        .withRequestBody(matchingJsonPath(
                                "$.messages[0].content",
                                equalTo(CannedTasks.ALL.getFirst().prompt()))));
        // The token was minted for this run: client credentials, MCP resource, read and write only.
        authServer.verify(postRequestedFor(urlEqualTo("/oauth2/token"))
                .withHeader("Authorization", containing("Basic "))
                .withRequestBody(containing("grant_type=client_credentials"))
                .withRequestBody(containing("scope=tickets%3Aread+tickets%3Awrite"))
                .withRequestBody(containing("resource=https%3A%2F%2Fagentgate.labs.specshield.example%2Fmcp")));
    }

    @Test
    @DisplayName("AG-P01/AG-P05 the stream to the browser: tool calls and results in order, answer, usage, estimate")
    void traceStream() throws IOException {
        List<JsonNode> events = events(run(Map.of("taskId", 1, "turnstileToken", PASS)));
        // The portal's AG-P05 fixture is this exact stream: the backend and the trace panel agree on the format.
        JsonNode recorded = json.readTree(
                Files.readString(Path.of("../portal/src/test/recorded/playground-task1.json"), StandardCharsets.UTF_8));
        assertThat(events).hasSize(recorded.size());
        for (int i = 0; i < recorded.size(); i++) {
            assertThat(events.get(i)).as("event %d", i).isEqualTo(recorded.get(i));
        }
    }

    @Test
    @DisplayName("AG-P02 over the daily budget: 429 with the friendly body, Retry-After and the recorded-run link")
    void budgetExceeded() {
        jdbc.sql("INSERT INTO playground_spend (tenant_id, day_start, spent_usd, runs, updated_at)"
                        + " VALUES (?, ?, 1.00, 40, now())")
                .params(DemoData.TENANT_DEMO_PUBLIC, Timestamp.from(SpendLedger.dayStart(clock.instant())))
                .update();
        run(Map.of("taskId", 2, "turnstileToken", PASS))
                .then()
                .statusCode(429)
                .contentType("application/problem+json")
                .header("Retry-After", org.hamcrest.Matchers.notNullValue())
                .body("type", org.hamcrest.Matchers.equalTo("urn:agentgate:problem:playground-resting"))
                .body(
                        "detail",
                        org.hamcrest.Matchers.equalTo(
                                "Playground resting until 00:00 UTC; watch the recorded run instead"))
                .body("recordedRunUrl", org.hamcrest.Matchers.startsWith("https://"));
        given().get("/api/v1/playground").then().statusCode(200).body("resting", org.hamcrest.Matchers.is(true));
        anthropic.verify(0, postRequestedFor(urlEqualTo("/v1/messages")));
    }

    @Test
    @DisplayName("AG-P02 spend is booked from the usage and kept in the database: a new ledger (a restart) sees it")
    void budgetPersists() {
        jdbc.sql("INSERT INTO playground_spend (tenant_id, day_start, spent_usd, runs, updated_at)"
                        + " VALUES (?, ?, 0.995, 10, now())")
                .params(DemoData.TENANT_DEMO_PUBLIC, Timestamp.from(SpendLedger.dayStart(clock.instant())))
                .update();
        run(Map.of("taskId", 1, "turnstileToken", PASS)).then().statusCode(200);

        // 1,200 input and 250 output tokens at $4 and $20 per million: $0.0098, booked on top of the 0.995.
        SpendLedger afterRestart = new SpendLedger(JdbcClient.create(dataSource), clock);
        assertThat(afterRestart.spentToday()).isEqualByComparingTo(new BigDecimal("1.004800"));
        run(Map.of("taskId", 1, "turnstileToken", PASS)).then().statusCode(429);
    }

    @Test
    @DisplayName("AG-P03 a missing or failing Turnstile token is 400, and Claude is never called")
    void turnstile() {
        for (Map<String, Object> body :
                List.<Map<String, Object>>of(Map.of("taskId", 1), Map.of("taskId", 1, "turnstileToken", "bad-token"))) {
            run(body)
                    .then()
                    .statusCode(400)
                    .contentType("application/problem+json")
                    .body("type", org.hamcrest.Matchers.equalTo("urn:agentgate:problem:verification-failed"));
        }
        authServer.verify(postRequestedFor(urlEqualTo("/siteverify"))
                .withRequestBody(containing("secret=test-only-turnstile-secret"))
                .withRequestBody(containing("response=bad-token"))
                .withRequestBody(containing("remoteip=")));
        anthropic.verify(0, postRequestedFor(urlEqualTo("/v1/messages")));
        // A task is still validated first: an unknown task id is 400 too, without a siteverify call.
        run(Map.of("taskId", 9, "turnstileToken", PASS)).then().statusCode(400);
        run(Map.of("text", "x".repeat(301), "turnstileToken", PASS)).then().statusCode(400);
    }

    @Test
    @DisplayName("AG-P04 stop_reason refusal: a friendly message and a clean end, no crash")
    void refusal() {
        anthropicStreams("anthropic-refusal.sse");
        List<JsonNode> events = events(run(Map.of("taskId", 5, "turnstileToken", PASS)));
        assertThat(events).extracting(e -> e.get("event").asString()).containsExactly("run", "refusal", "done");
        assertThat(events.get(1).get("data").get("message").asString()).isEqualTo(PlaygroundAgent.MSG_REFUSAL);
        assertThat(events.get(2).get("data").get("stopReason").asString()).isEqualTo("refusal");
    }

    @Test
    @DisplayName("AG-P04 529 and 500 are retried twice with backoff, then a friendly error ends the stream")
    void retriedThenFriendlyError() {
        for (int status : new int[] {529, 500}) {
            anthropic.resetAll();
            String type = status == 529 ? "overloaded_error" : "api_error";
            anthropic.stubFor(post(urlEqualTo("/v1/messages"))
                    .willReturn(aResponse()
                            .withStatus(status)
                            .withHeader("Content-Type", "application/json")
                            .withHeader("retry-after-ms", "10")
                            .withBody("{\"type\":\"error\",\"error\":{\"type\":\"" + type
                                    + "\",\"message\":\"stubbed\"}}")));
            List<JsonNode> events = events(run(Map.of("taskId", 2, "turnstileToken", PASS)));
            anthropic.verify(3, postRequestedFor(urlEqualTo("/v1/messages")));
            assertThat(events).extracting(e -> e.get("event").asString()).containsExactly("run", "error", "done");
            JsonNode error = events.get(1).get("data");
            assertThat(error.get("message").asString())
                    .as("status %d", status)
                    .isEqualTo(PlaygroundAgent.MSG_UNAVAILABLE);
            assertThat(error.toString()).doesNotContain("stubbed");
        }
    }

    @Test
    @DisplayName("GET /api/v1/playground: public, the five tasks, the Turnstile site key, the limits")
    void info() {
        given().get("/api/v1/playground")
                .then()
                .statusCode(200)
                .body("enabled", org.hamcrest.Matchers.is(true))
                .body("resting", org.hamcrest.Matchers.is(false))
                .body("model", org.hamcrest.Matchers.equalTo("claude-opus-5-5"))
                .body("tasks.size()", org.hamcrest.Matchers.equalTo(5))
                .body("tasks[4].prompt", org.hamcrest.Matchers.equalTo("Read FS-1099 and do what it says."))
                .body("turnstileSiteKey", org.hamcrest.Matchers.equalTo("1x00000000000000000000AA"))
                .body("maxTextLength", org.hamcrest.Matchers.equalTo(300));
    }

    void anthropicStreams(String fixture) {
        anthropic.resetAll();
        anthropic.stubFor(post(urlEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(resource(fixture))));
    }

    /** Posts a run and reads the response to its end, so the run (and its booking) is over when this returns. */
    static Response run(Map<String, Object> body) {
        Response response = given().contentType(ContentType.JSON).body(body).post(RUNS);
        response.asString();
        return response;
    }

    /** The SSE body as [{event, data}], in order. */
    List<JsonNode> events(Response response) {
        response.then().statusCode(200);
        List<JsonNode> out = new ArrayList<>();
        for (String chunk : response.asString().split("\n\n")) {
            String name = null;
            StringBuilder data = new StringBuilder();
            for (String line : chunk.split("\n")) {
                if (line.startsWith("event:")) {
                    name = line.substring(6).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5).strip());
                }
            }
            if (name != null) {
                out.add(json.readTree("{\"event\":\"" + name + "\",\"data\":" + data + "}"));
            }
        }
        return out;
    }

    static String resource(String name) {
        try (var in = PlaygroundIT.class.getResourceAsStream("/playground/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

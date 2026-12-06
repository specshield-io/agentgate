package com.specshield.agentgate.playground;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.specshield.agentgate.PostgresContainerConfig;
import com.specshield.agentgate.TestTokens;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.util.Map;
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

/** AG-P03 the per-visitor limit at its default (5 runs an hour from one IP), in a context of its own. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "agentgate.playground.enabled=true",
            "agentgate.playground.api-key=test-only-anthropic-key",
            "agentgate.playground.token.client-secret=test-only-playground-secret",
            "agentgate.playground.turnstile.secret=test-only-turnstile-secret",
        })
@Import(PostgresContainerConfig.class)
class PlaygroundLimitsIT {

    static final TestTokens TOKENS = new TestTokens();

    @RegisterExtension
    static WireMockExtension stubs = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestTokens.register(registry, stubs::baseUrl);
        registry.add("agentgate.playground.base-url", stubs::baseUrl);
        registry.add("agentgate.playground.token.uri", () -> stubs.baseUrl() + "/oauth2/token");
        registry.add("agentgate.playground.turnstile.verify-url", () -> stubs.baseUrl() + "/siteverify");
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        jdbc.sql("DELETE FROM playground_spend").update();
        stubs.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
        stubs.stubFor(post(urlEqualTo("/oauth2/token"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"test-only-token\",\"token_type\":\"Bearer\"}")));
        stubs.stubFor(post(urlEqualTo("/siteverify"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"success\":true}")));
        stubs.stubFor(post(urlEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(PlaygroundIT.resource("anthropic-task1.sse"))));
    }

    @Test
    @DisplayName("AG-P03 the 6th run in an hour from one IP is 429 with Retry-After; Claude was called 5 times")
    void sixthRunInAnHour() {
        for (int i = 1; i <= 5; i++) {
            run().then().statusCode(200);
        }
        run().then()
                .statusCode(429)
                .contentType("application/problem+json")
                .header("Retry-After", notNullValue())
                .body("type", equalTo("urn:agentgate:problem:too-many-requests"))
                .body("title", equalTo("Too many runs"));
        stubs.verify(5, postRequestedFor(urlEqualTo("/v1/messages")));
    }

    /** Reads each stream to its end: runs are sequential, as one visitor's would be. */
    static io.restassured.response.Response run() {
        io.restassured.response.Response response = given().contentType(ContentType.JSON)
                .body(Map.of("taskId", 2, "turnstileToken", "any-token"))
                .post("/api/v1/playground/runs");
        response.asString();
        return response;
    }
}

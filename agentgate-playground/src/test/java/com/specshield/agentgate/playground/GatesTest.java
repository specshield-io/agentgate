package com.specshield.agentgate.playground;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Turnstile, the token source and the per-visitor limiter, each against a stub or a controlled clock. */
class GatesTest {

    @RegisterExtension
    static WireMockExtension stubs = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    PlaygroundProperties properties() {
        return Fixtures.properties(stubs.baseUrl() + "/token", stubs.baseUrl() + "/siteverify");
    }

    @Test
    @DisplayName("Turnstile: siteverify decides; empty or oversized tokens fail without a call; outage is UNAVAILABLE")
    void turnstile() {
        TurnstileVerifier verifier = new TurnstileVerifier(properties());
        stubs.stubFor(post(urlEqualTo("/siteverify"))
                .withRequestBody(containing("response=good"))
                .willReturn(json("{\"success\":true}")));
        stubs.stubFor(post(urlEqualTo("/siteverify"))
                .withRequestBody(containing("response=bad"))
                .willReturn(json("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}")));
        assertThat(verifier.verify("good", "203.0.113.7")).isEqualTo(TurnstileVerifier.Outcome.PASSED);
        assertThat(verifier.verify("bad", "203.0.113.7")).isEqualTo(TurnstileVerifier.Outcome.FAILED);
        assertThat(verifier.verify(null, "x")).isEqualTo(TurnstileVerifier.Outcome.FAILED);
        assertThat(verifier.verify("t".repeat(2049), "x")).isEqualTo(TurnstileVerifier.Outcome.FAILED);
        stubs.verify(2, postRequestedFor(urlEqualTo("/siteverify")));
        stubs.verify(postRequestedFor(urlEqualTo("/siteverify"))
                .withRequestBody(containing("secret=test-only-turnstile"))
                .withRequestBody(containing("remoteip=203.0.113.7"))
                .withRequestBody(containing("idempotency_key=")));
        stubs.stubFor(post(urlEqualTo("/siteverify"))
                .withRequestBody(containing("response=outage"))
                .willReturn(aResponse().withStatus(503)));
        assertThat(verifier.verify("outage", "x")).isEqualTo(TurnstileVerifier.Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("the MCP token: client credentials, basic auth, MCP resource, read and write scopes only")
    void mcpToken() {
        McpTokens tokens = new McpTokens(properties());
        stubs.stubFor(post(urlEqualTo("/token")).willReturn(json("{\"access_token\":\"minted\",\"expires_in\":599}")));
        assertThat(tokens.mint()).isEqualTo("minted");
        stubs.verify(postRequestedFor(urlEqualTo("/token"))
                .withHeader("Authorization", equalTo("Basic YWdlbnRnYXRlLXBsYXlncm91bmQ6dGVzdC1vbmx5LXNlY3JldA=="))
                .withRequestBody(containing("grant_type=client_credentials"))
                .withRequestBody(containing("scope=tickets%3Aread+tickets%3Awrite"))
                .withRequestBody(containing("resource=https%3A%2F%2Fagentgate.labs.specshield.example%2Fmcp")));

        stubs.stubFor(post(urlEqualTo("/token")).willReturn(json("{\"token_type\":\"Bearer\"}")));
        assertThatIllegalStateException().isThrownBy(tokens::mint).withMessageNotContaining("test-only-secret");
        stubs.stubFor(post(urlEqualTo("/token")).willReturn(aResponse().withStatus(401)));
        assertThatIllegalStateException().isThrownBy(tokens::mint).withMessageNotContaining("test-only-secret");
    }

    @Test
    @DisplayName("per visitor: the hourly limit, then the daily one, each with the wait; other visitors unaffected")
    void visitorLimits() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        Clock clock = new Clock() {
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            public Instant instant() {
                return now.get();
            }
        };
        // Fixtures: 2 an hour, 3 a day.
        VisitorLimiter limiter = new VisitorLimiter(properties(), clock);
        assertThat(limiter.tryRun("a")).isEmpty();
        assertThat(limiter.tryRun("a")).isEmpty();
        assertThat(limiter.tryRun("a").orElseThrow()).isBetween(1L, 3601L);
        assertThat(limiter.tryRun("b")).isEmpty();
        now.set(now.get().plus(Duration.ofMinutes(61)));
        assertThat(limiter.tryRun("a")).isEmpty();
        assertThat(limiter.tryRun("a").orElseThrow()).isGreaterThan(3600L);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
        return aResponse().withHeader("Content-Type", "application/json").withBody(body);
    }
}

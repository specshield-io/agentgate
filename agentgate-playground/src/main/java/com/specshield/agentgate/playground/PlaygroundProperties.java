package com.specshield.agentgate.playground;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Playground settings. Off by default: with {@code enabled=false} no Anthropic client exists, nothing calls the
 * Anthropic API and {@code POST /api/v1/playground/runs} answers 503.
 *
 * @param enabled whether the playground may call the Anthropic API
 * @param model the Claude model id
 * @param apiKey the Anthropic API key; required when enabled, from the environment only, never committed
 * @param baseUrl the Anthropic API base URL; empty for the SDK default (tests point it at WireMock)
 * @param maxTokens the per-request output limit
 * @param timeout the whole run's deadline, retries and pause_turn continuations included
 * @param maxRetries the SDK's retries of 408, 409, 429 and 5xx before a stream starts (the SDK default is 2)
 * @param mcpUrl the AgentGate MCP endpoint the Anthropic API connects to, and the token's resource (audience)
 * @param token how the backend gets a fresh MCP token for each run
 * @param turnstile the human check before each run
 * @param limits per-visitor and global run limits
 * @param dailyBudgetUsd the estimated spend after which the playground rests until 00:00 UTC
 * @param recordedRunUrl the recorded session (AG-P07) offered while the playground rests
 * @param prices list prices per model, US dollars per million tokens, for the cost estimate
 */
@ConfigurationProperties("agentgate.playground")
public record PlaygroundProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue(DEFAULT_MODEL) String model,
        String apiKey,
        String baseUrl,
        @DefaultValue("4096") long maxTokens,
        @DefaultValue("60s") Duration timeout,
        @DefaultValue("2") int maxRetries,
        @DefaultValue(DEFAULT_MCP_URL) URI mcpUrl,
        @DefaultValue Token token,
        @DefaultValue Turnstile turnstile,
        @DefaultValue Limits limits,
        @DefaultValue("1.00") BigDecimal dailyBudgetUsd,
        @DefaultValue(DEFAULT_RECORDED_RUN_URL) URI recordedRunUrl,
        Map<String, Price> prices) {

    public static final String DEFAULT_MODEL = "claude-opus-5-5";
    public static final String DEFAULT_MCP_URL = "https://agentgate.labs.specshield.example/mcp";
    public static final String DEFAULT_RECORDED_RUN_URL =
            "https://agentgate.labs.specshield.example/playground/recorded";

    /** Free text a visitor may type instead of a canned task, in characters. */
    public static final int MAX_TEXT_LENGTH = 300;

    public PlaygroundProperties {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("agentgate.playground.model must not be blank");
        }
        if (enabled && (apiKey == null || apiKey.isBlank())) {
            throw new IllegalArgumentException(
                    "agentgate.playground.api-key is required when agentgate.playground.enabled=true");
        }
        if (enabled && (turnstile.secret() == null || turnstile.secret().isBlank())) {
            throw new IllegalArgumentException(
                    "agentgate.playground.turnstile.secret is required when agentgate.playground.enabled=true");
        }
        if (enabled && (token.clientSecret() == null || token.clientSecret().isBlank())) {
            throw new IllegalArgumentException(
                    "agentgate.playground.token.client-secret is required when agentgate.playground.enabled=true");
        }
        if (maxTokens < 1 || maxRetries < 0 || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("agentgate.playground: max-tokens, max-retries or timeout out of range");
        }
        if (dailyBudgetUsd.signum() < 0) {
            throw new IllegalArgumentException("agentgate.playground.daily-budget-usd must not be negative");
        }
        prices = prices == null ? Map.of() : Map.copyOf(prices);
    }

    /** The playground's OAuth client (client credentials). The secret is plain here; the auth server holds a hash. */
    public record Token(
            @DefaultValue("http://localhost:9000/oauth2/token")
            URI uri,

            @DefaultValue("agentgate-playground") String clientId,
            String clientSecret) {

        @Override
        public String toString() {
            return "Token[uri=" + uri + ", clientId=" + clientId + ", clientSecret=" + redact(clientSecret) + "]";
        }
    }

    /**
     * Cloudflare Turnstile. The defaults are Cloudflare's documented test keys, which always pass and only accept the
     * dummy token {@code XXXX.DUMMY.TOKEN.XXXX}; production sets real keys.
     */
    public record Turnstile(
            @DefaultValue("1x00000000000000000000AA") String siteKey,
            String secret,

            @DefaultValue("https://challenges.cloudflare.com/turnstile/v0/siteverify")
            URI verifyUrl) {

        @Override
        public String toString() {
            return "Turnstile[siteKey=" + siteKey + ", secret=" + redact(secret) + ", verifyUrl=" + verifyUrl + "]";
        }
    }

    /** Runs per visitor (by client IP) and at once. */
    public record Limits(
            @DefaultValue("5") int runsPerHour,
            @DefaultValue("20") int runsPerDay,
            @DefaultValue("3") int concurrentRuns) {}

    /** US dollars per million tokens. */
    public record Price(
            BigDecimal inputPerMtok,
            BigDecimal outputPerMtok,
            BigDecimal cacheWritePerMtok,
            BigDecimal cacheReadPerMtok) {}

    /** Never print the secrets. */
    @Override
    public String toString() {
        return "PlaygroundProperties[enabled=" + enabled + ", model=" + model + ", apiKey=" + redact(apiKey)
                + ", mcpUrl=" + mcpUrl + ", token=" + token + ", turnstile=" + turnstile + "]";
    }

    static String redact(String secret) {
        return secret == null || secret.isBlank() ? "<unset>" : "<redacted>";
    }
}

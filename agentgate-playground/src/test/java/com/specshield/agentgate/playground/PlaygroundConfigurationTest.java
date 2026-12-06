package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.anthropic.client.AnthropicClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PlaygroundConfigurationTest {

    static final String[] ENABLED = {
        "agentgate.playground.enabled=true",
        "agentgate.playground.api-key=test-only-key",
        "agentgate.playground.turnstile.secret=test-only-turnstile-secret",
        "agentgate.playground.token.client-secret=test-only-client-secret",
        "agentgate.playground.prices.claude-opus-5-5.input-per-mtok=4.00",
        "agentgate.playground.prices.claude-opus-5-5.output-per-mtok=20.00",
    };

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(PlaygroundConfiguration.class));

    @Test
    @DisplayName("disabled by default: no Anthropic client, no agent, the documented defaults")
    void disabledByDefault() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(AnthropicClient.class).doesNotHaveBean(PlaygroundAgent.class);
            PlaygroundProperties p = context.getBean(PlaygroundProperties.class);
            assertThat(p.enabled()).isFalse();
            assertThat(p.model()).isEqualTo("claude-opus-5-5");
            assertThat(p.maxTokens()).isEqualTo(4096);
            assertThat(p.timeout()).hasSeconds(60);
            assertThat(p.maxRetries()).isEqualTo(2);
            assertThat(p.mcpUrl()).hasToString("https://agentgate.labs.specshield.example/mcp");
            assertThat(p.dailyBudgetUsd()).isEqualByComparingTo("1.00");
            assertThat(p.limits().runsPerHour()).isEqualTo(5);
            assertThat(p.limits().runsPerDay()).isEqualTo(20);
            assertThat(p.token().clientId()).isEqualTo("agentgate-playground");
        });
    }

    @Test
    @DisplayName("enabled with its secrets and a price: client and agent exist (no request is made)")
    void enabledWithKey() {
        runner.withPropertyValues(ENABLED)
                .run(context ->
                        assertThat(context).hasSingleBean(AnthropicClient.class).hasSingleBean(PlaygroundAgent.class));
    }

    @Test
    @DisplayName("enabled without a key, a Turnstile secret, a client secret or a price for the model fails at startup")
    void enabledIncompleteFails() {
        runner.withPropertyValues("agentgate.playground.enabled=true")
                .run(c -> assertThat(c).hasFailed());
        for (String missing : new String[] {"api-key", "turnstile.secret", "token.client-secret", "prices"}) {
            String[] props = java.util.Arrays.stream(ENABLED)
                    .filter(p -> !p.startsWith("agentgate.playground." + missing))
                    .toArray(String[]::new);
            runner.withPropertyValues(props).run(c -> assertThat(c).as(missing).hasFailed());
        }
        runner.withPropertyValues(ENABLED)
                .withPropertyValues("agentgate.playground.model=claude-unpriced")
                .run(c -> assertThat(c).hasFailed());
    }

    @Test
    @DisplayName("no secret ever appears in toString")
    void redaction() {
        runner.withPropertyValues(ENABLED).run(context -> {
            String text = context.getBean(PlaygroundProperties.class).toString();
            assertThat(text)
                    .contains("<redacted>")
                    .doesNotContain("test-only-key", "test-only-turnstile-secret", "test-only-client-secret");
        });
        runner.run(context -> assertThat(
                        context.getBean(PlaygroundProperties.class).toString())
                .contains("apiKey=<unset>"));
    }
}

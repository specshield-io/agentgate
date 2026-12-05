package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.anthropic.client.AnthropicClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PlaygroundConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(PlaygroundConfiguration.class));

    @Test
    @DisplayName("disabled by default: no Anthropic client, default model")
    void disabledByDefault() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(AnthropicClient.class);
            PlaygroundProperties properties = context.getBean(PlaygroundProperties.class);
            assertThat(properties.enabled()).isFalse();
            assertThat(properties.model()).isEqualTo("claude-opus-5-5");
        });
    }

    @Test
    @DisplayName("enabled with a key: an Anthropic client exists (no request is made)")
    void enabledWithKey() {
        runner.withPropertyValues("agentgate.playground.enabled=true", "agentgate.playground.api-key=test-only-key")
                .run(context -> assertThat(context).hasSingleBean(AnthropicClient.class));
    }

    @Test
    @DisplayName("enabled without a key fails at startup")
    void enabledWithoutKeyFails() {
        runner.withPropertyValues("agentgate.playground.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("a blank model is rejected and the key never appears in toString")
    void validationAndRedaction() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PlaygroundProperties(false, " ", null));
        assertThat(new PlaygroundProperties(true, "m", "test-only-key").toString())
                .contains("<redacted>")
                .doesNotContain("test-only-key");
        assertThat(new PlaygroundProperties(false, "m", null).toString()).contains("<unset>");
        assertThat(new PlaygroundProperties(false, "m", " ").toString()).contains("<unset>");
    }
}

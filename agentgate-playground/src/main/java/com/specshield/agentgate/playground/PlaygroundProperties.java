package com.specshield.agentgate.playground;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Playground settings. Off by default: with {@code enabled=false} no Anthropic client exists and nothing calls the
 * Anthropic API.
 *
 * @param enabled whether the playground may call the Anthropic API
 * @param model the Claude model id
 * @param apiKey the Anthropic API key; required when enabled, from the environment only, never committed
 */
@ConfigurationProperties("agentgate.playground")
public record PlaygroundProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue(DEFAULT_MODEL) String model,
        String apiKey) {

    public static final String DEFAULT_MODEL = "claude-opus-5-5";

    public PlaygroundProperties {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("agentgate.playground.model must not be blank");
        }
        if (enabled && (apiKey == null || apiKey.isBlank())) {
            throw new IllegalArgumentException(
                    "agentgate.playground.api-key is required when agentgate.playground.enabled=true");
        }
    }

    /** Never print the key. */
    @Override
    public String toString() {
        return "PlaygroundProperties[enabled=" + enabled + ", model=" + model + ", apiKey="
                + (apiKey == null || apiKey.isBlank() ? "<unset>" : "<redacted>") + "]";
    }
}

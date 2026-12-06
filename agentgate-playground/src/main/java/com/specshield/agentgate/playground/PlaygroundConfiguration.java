package com.specshield.agentgate.playground;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Anthropic client and the agent exist only when the playground is enabled. The gates, ledger and controller are
 * components of this package, picked up by the application's component scan.
 */
@AutoConfiguration
@EnableConfigurationProperties(PlaygroundProperties.class)
public class PlaygroundConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "agentgate.playground", name = "enabled", havingValue = "true")
    AnthropicClient anthropicClient(PlaygroundProperties properties) {
        AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder()
                .apiKey(properties.apiKey())
                // Per request; the run as a whole has the same deadline (PlaygroundService).
                .timeout(properties.timeout())
                // Retries 408, 409, 429 and 5xx (529 overloaded included) with backoff, before a stream starts.
                .maxRetries(properties.maxRetries());
        if (properties.baseUrl() != null && !properties.baseUrl().isBlank()) {
            builder.baseUrl(properties.baseUrl());
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "agentgate.playground", name = "enabled", havingValue = "true")
    Pricing playgroundPricing(PlaygroundProperties properties) {
        Pricing pricing = new Pricing(properties.prices());
        if (!pricing.knows(properties.model())) {
            throw new IllegalArgumentException(
                    "agentgate.playground.prices has no price for the model " + properties.model());
        }
        return pricing;
    }

    @Bean
    @ConditionalOnProperty(prefix = "agentgate.playground", name = "enabled", havingValue = "true")
    PlaygroundAgent playgroundAgent(
            AnthropicClient client, PlaygroundProperties properties, Pricing pricing, ObjectProvider<JsonMapper> json) {
        return new PlaygroundAgent(
                client,
                properties,
                pricing,
                json.getIfAvailable(() -> JsonMapper.builder().build()));
    }
}

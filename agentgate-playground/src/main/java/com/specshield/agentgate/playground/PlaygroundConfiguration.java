package com.specshield.agentgate.playground;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Creates the Anthropic client only when the playground is enabled. */
@AutoConfiguration
@EnableConfigurationProperties(PlaygroundProperties.class)
public class PlaygroundConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "agentgate.playground", name = "enabled", havingValue = "true")
    AnthropicClient anthropicClient(PlaygroundProperties properties) {
        return AnthropicOkHttpClient.builder().apiKey(properties.apiKey()).build();
    }
}

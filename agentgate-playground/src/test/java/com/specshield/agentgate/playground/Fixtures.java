package com.specshield.agentgate.playground;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

final class Fixtures {

    private Fixtures() {}

    static PlaygroundProperties properties() {
        return properties("http://127.0.0.1:1/token", "http://127.0.0.1:1/siteverify");
    }

    static PlaygroundProperties properties(String tokenUri, String verifyUrl) {
        return new PlaygroundProperties(
                true,
                PlaygroundProperties.DEFAULT_MODEL,
                "test-only-key",
                null,
                4096,
                Duration.ofSeconds(60),
                2,
                URI.create(PlaygroundProperties.DEFAULT_MCP_URL),
                new PlaygroundProperties.Token(URI.create(tokenUri), "agentgate-playground", "test-only-secret"),
                new PlaygroundProperties.Turnstile(
                        "1x00000000000000000000AA", "test-only-turnstile", URI.create(verifyUrl)),
                new PlaygroundProperties.Limits(2, 3, 1),
                new BigDecimal("1.00"),
                URI.create(PlaygroundProperties.DEFAULT_RECORDED_RUN_URL),
                Map.of());
    }
}

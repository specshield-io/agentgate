package com.specshield.agentgate.playground;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cloudflare Turnstile server-side validation (siteverify). Tokens are single use and valid for 300 s, so every run
 * needs a fresh one. Neither the token nor the secret is ever logged.
 */
@Component
class TurnstileVerifier {

    /** Cloudflare's documented maximum token length. */
    static final int MAX_TOKEN_LENGTH = 2048;

    private static final Logger log = LoggerFactory.getLogger(TurnstileVerifier.class);

    enum Outcome {
        PASSED,
        FAILED,
        UNAVAILABLE
    }

    private final PlaygroundProperties.Turnstile settings;
    private final RestClient http;

    TurnstileVerifier(PlaygroundProperties properties) {
        this.settings = properties.turnstile();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    Outcome verify(String token, String clientIp) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return Outcome.FAILED;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("secret", settings.secret());
        form.add("response", token);
        form.add("remoteip", clientIp);
        form.add("idempotency_key", UUID.randomUUID().toString());
        try {
            Map<String, Object> result = http.post()
                    .uri(settings.verifyUrl())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
            if (result != null && Boolean.TRUE.equals(result.get("success"))) {
                return Outcome.PASSED;
            }
            Object codes = result == null ? List.of() : result.getOrDefault("error-codes", List.of());
            log.info("turnstile verification failed: {}", codes);
            return Outcome.FAILED;
        } catch (RestClientException e) {
            log.warn("turnstile siteverify unreachable: {}", e.getClass().getSimpleName());
            return Outcome.UNAVAILABLE;
        }
    }
}

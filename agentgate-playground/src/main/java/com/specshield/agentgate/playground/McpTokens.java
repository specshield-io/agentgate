package com.specshield.agentgate.playground;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Mints a fresh MCP access token for each run: client credentials for the playground client, {@code resource} = the MCP
 * endpoint (RFC 8707, so {@code aud} is the MCP resource) and the scopes {@code tickets:read tickets:write} only. The
 * authorization server makes it a 10-minute token for the demo-public tenant (ADR 0008). Never cached, never logged.
 */
@Component
class McpTokens {

    static final String SCOPES = "tickets:read tickets:write";

    private final PlaygroundProperties properties;
    private final RestClient http;

    McpTokens(PlaygroundProperties properties) {
        this.properties = properties;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /** The access token, or an exception whose message holds no secret. */
    String mint() {
        PlaygroundProperties.Token client = properties.token();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", SCOPES);
        form.add("resource", properties.mcpUrl().toString());
        Map<String, Object> body;
        try {
            body = http.post()
                    .uri(client.uri())
                    .headers(h -> h.setBasicAuth(client.clientId(), client.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (RestClientException e) {
            throw new IllegalStateException(
                    "token request failed: " + e.getClass().getSimpleName());
        }
        Object token = body == null ? null : body.get("access_token");
        if (!(token instanceof String s) || s.isBlank()) {
            throw new IllegalStateException("token response has no access_token");
        }
        return s;
    }
}

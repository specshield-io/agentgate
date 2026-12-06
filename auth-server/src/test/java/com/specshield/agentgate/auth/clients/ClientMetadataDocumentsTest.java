package com.specshield.agentgate.auth.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.auth.config.AuthProperties;
import com.specshield.agentgate.auth.tokens.ResourceIndicatorsTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import tools.jackson.databind.json.JsonMapper;

class ClientMetadataDocumentsTest {

    static final String URL = "https://client.test/meta.json";
    private final ClientPolicy policy = new ClientPolicy(ResourceIndicatorsTest.PROPERTIES);
    private final AuthProperties.ClientMetadataDocuments settings =
            new AuthProperties.ClientMetadataDocuments(true, Duration.ofMinutes(10), null, 0, 2);
    private final JsonMapper json = JsonMapper.builder().build();

    private ClientMetadataDocuments documents(MetadataFetcher fetcher) {
        return new ClientMetadataDocuments(
                fetcher, policy, settings, Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC));
    }

    private static String doc(String clientId, String redirects) {
        return """
                {"client_id":"%s","client_name":"Test","redirect_uris":%s}""".formatted(clientId, redirects);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://client.test/meta.json", "https://client.test/a/b"})
    @DisplayName("https URLs with a path are metadata document client ids")
    void metadataUrls(String url) {
        assertThat(ClientMetadataDocuments.isMetadataUrl(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://client.test/meta.json",
                "https://client.test",
                "https://client.test/",
                "https://user@client.test/meta.json",
                "https://client.test/meta.json#x",
                "https://client.test/meta.json?x=1",
                "agentgate-portal",
                "https://client.test/a b"
            })
    @DisplayName("everything else is not")
    void notMetadataUrls(String url) {
        assertThat(ClientMetadataDocuments.isMetadataUrl(url)).isFalse();
        assertThat(ClientMetadataDocuments.isMetadataUrl(null)).isFalse();
    }

    @Test
    @DisplayName("a valid document becomes a public MCP client with consent, PKCE and the MCP resource only")
    void validDocument() {
        var client = documents(url -> fetched(doc(URL, "[\"http://127.0.0.1:3000/cb\",\"myapp:/cb\"]")))
                .resolve(URL)
                .orElseThrow();
        assertThat(client.getClientId()).isEqualTo(URL);
        assertThat(client.getClientName()).isEqualTo("Test");
        assertThat(client.getRedirectUris()).containsExactlyInAnyOrder("http://127.0.0.1:3000/cb", "myapp:/cb");
        assertThat(client.getAuthorizationGrantTypes())
                .containsExactlyInAnyOrder(
                        AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN);
        assertThat(client.getClientSettings().isRequireProofKey()).isTrue();
        assertThat(client.getClientSettings().isRequireAuthorizationConsent()).isTrue();
        assertThat(ClientPolicy.allowedResources(client)).containsExactly("https://a.test/mcp");
        assertThat(client.getScopes()).containsExactlyInAnyOrderElementsOf(Scopes.ALL);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[]",
                "{\"client_id\":\"https://other.test/meta.json\",\"client_name\":\"T\",\"redirect_uris\":[\"https://c.test/cb\"]}",
                "{\"client_id\":\"" + URL + "\",\"redirect_uris\":[\"https://c.test/cb\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\" \",\"redirect_uris\":[\"https://c.test/cb\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\"}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":\"https://c.test/cb\"}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"javascript:alert(1)\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"http://evil.test/cb\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"https://c.test/cb#f\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[1]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"https://c.test/cb\"],"
                        + "\"token_endpoint_auth_method\":\"client_secret_basic\"}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"https://c.test/cb\"],"
                        + "\"grant_types\":[\"client_credentials\"]}",
                "{\"client_id\":\"" + URL + "\",\"client_name\":\"T\",\"redirect_uris\":[\"https://c.test/cb\"],"
                        + "\"response_types\":\"code\"}",
                "not json"
            })
    @DisplayName("invalid documents are refused")
    void invalidDocuments(String body) {
        assertThat(documents(url -> fetched(body)).resolve(URL)).isEmpty();
    }

    @Test
    @DisplayName("a too long client name is refused")
    void longName() {
        var node = json.readTree("{\"client_id\":\"" + URL + "\",\"client_name\":\"" + "x".repeat(101)
                + "\",\"redirect_uris\":[\"https://c.test/cb\"]}");
        assertThatThrownBy(() -> documents(url -> fetched("{}")).toClient(URL, node))
                .isInstanceOf(ClientMetadataDocuments.InvalidMetadataException.class);
    }

    @Test
    @DisplayName("documents and failures are cached; a failed fetch is not retried at once; the cache is bounded")
    void caching() {
        AtomicInteger fetches = new AtomicInteger();
        ClientMetadataDocuments docs = documents(url -> {
            fetches.incrementAndGet();
            if (url.toString().endsWith("broken.json")) {
                throw new IOException("down");
            }
            return fetched(doc(url.toString(), "[\"https://c.test/cb\"]"));
        });
        assertThat(docs.resolve(URL)).isPresent();
        assertThat(docs.resolve(URL)).isPresent();
        assertThat(docs.resolve("https://client.test/broken.json")).isEmpty();
        assertThat(docs.resolve("https://client.test/broken.json")).isEmpty();
        assertThat(fetches).hasValue(2);
        assertThat(docs.resolve("agentgate-portal")).isEmpty();
        assertThat(docs.resolve("https://client.test/third.json")).isPresent();
        assertThat(docs.resolve(URL)).isPresent(); // evicted (max 2), fetched again
        assertThat(fetches).hasValue(4);
    }

    @Test
    @DisplayName("Cache-Control max-age is honoured; no-store maps to zero (then the minimum applies)")
    void maxAge() {
        assertThat(HttpsMetadataFetcher.maxAge("public, max-age=120")).contains(Duration.ofSeconds(120));
        assertThat(HttpsMetadataFetcher.maxAge("no-store")).contains(Duration.ZERO);
        assertThat(HttpsMetadataFetcher.maxAge("")).isEmpty();
        assertThat(HttpsMetadataFetcher.maxAge("max-age=99999999999999999999")).isEmpty();
        assertThat(ClientMetadataDocuments.loggable("evil.test\r\nFAKE log")).isEqualTo("evil.test??FAKE?log");
    }

    @Test
    @DisplayName("the HTTPS fetcher refuses non-https, other ports, and hosts that resolve to private addresses")
    void fetcherRefusesUnsafeTargets() {
        HttpsMetadataFetcher fetcher = new HttpsMetadataFetcher(settings);
        assertThatThrownBy(() -> fetcher.fetch(java.net.URI.create("http://client.test/m.json")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> fetcher.fetch(java.net.URI.create("https://client.test:8443/m.json")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> fetcher.fetch(java.net.URI.create("https://127.0.0.1/m.json")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("public address");
        assertThatThrownBy(() -> fetcher.fetch(java.net.URI.create("https://[::1]/m.json")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("public address");
    }

    private static MetadataFetcher.Fetched fetched(String body) {
        return new MetadataFetcher.Fetched(body.getBytes(StandardCharsets.UTF_8), Optional.empty());
    }
}

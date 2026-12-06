package com.specshield.agentgate.auth.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.auth.config.AuthProperties;
import com.specshield.agentgate.auth.tokens.ResourceIndicatorsTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

class AgentGateClientRepositoryTest {

    private final ClientPolicy policy = new ClientPolicy(ResourceIndicatorsTest.PROPERTIES);
    private final AgentGateClientRepository repository =
            new AgentGateClientRepository(policy, "{noop}s", new AuthProperties.DynamicClients(true, 2), null);

    private static RegisteredClient dynamic(String id) {
        return RegisteredClient.withId(id)
                .clientId("c-" + id)
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://127.0.0.1/cb")
                .build();
    }

    @Test
    @DisplayName("first-party clients are found by id and client id")
    void firstParty() {
        assertThat(repository.findByClientId("agentgate-portal")).isNotNull();
        assertThat(repository.findById("agentgate-playground")).isNotNull();
        assertThat(repository.findByClientId("unknown")).isNull();
        assertThat(repository.findById("unknown")).isNull();
    }

    @Test
    @DisplayName("dynamic registrations are kept up to the maximum, oldest evicted")
    void eviction() {
        repository.save(dynamic("1"));
        repository.save(dynamic("2"));
        repository.save(dynamic("3"));
        assertThat(repository.findByClientId("c-1")).isNull();
        assertThat(repository.findById("1")).isNull();
        assertThat(repository.findByClientId("c-2")).isNotNull();
        assertThat(repository.findById("3")).isNotNull();
    }

    @Test
    @DisplayName("nobody can register a first-party or metadata-document client id; first-party updates are kept")
    void reservedIds() {
        RegisteredClient hijack =
                RegisteredClient.from(dynamic("x")).clientId("agentgate-portal").build();
        assertThatThrownBy(() -> repository.save(hijack)).isInstanceOf(IllegalArgumentException.class);
        RegisteredClient url = RegisteredClient.from(dynamic("y"))
                .clientId("https://c.test/meta.json")
                .build();
        assertThatThrownBy(() -> repository.save(url)).isInstanceOf(IllegalArgumentException.class);

        RegisteredClient upgraded = RegisteredClient.from(repository.findByClientId("agentgate-playground"))
                .clientSecret("{bcrypt}x")
                .build();
        repository.save(upgraded);
        assertThat(repository.findByClientId("agentgate-playground").getClientSecret())
                .isEqualTo("{bcrypt}x");
    }

    @Test
    @DisplayName("the MCP policy drops grants and scopes AgentGate does not offer")
    void mcpPolicy() {
        RegisteredClient requested = RegisteredClient.from(dynamic("z"))
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("approvals:decide")
                .scope("tickets:read")
                .build();
        RegisteredClient client = policy.mcpClient(requested);
        assertThat(client.getAuthorizationGrantTypes())
                .containsExactlyInAnyOrder(
                        AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN);
        assertThat(client.getScopes()).containsExactly("tickets:read");
        assertThat(client.getTokenSettings().isReuseRefreshTokens()).isFalse();
        assertThat(client.getTokenSettings().getAccessTokenTimeToLive()).hasMinutes(10);
        assertThat(client.getTokenSettings().getRefreshTokenTimeToLive()).hasHours(8);
    }
}

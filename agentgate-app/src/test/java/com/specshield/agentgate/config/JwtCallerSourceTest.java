package com.specshield.agentgate.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.domain.ActorType;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtCallerSourceTest {

    static final String TENANT = "1e029237-1173-301e-bf5a-f725ba86a08a";
    static final String USER = "f968d35b-b77c-3bf3-b6f7-91cb718d8de3";

    final JwtCallerSource source = new JwtCallerSource(new JwtCallerSource.Properties(List.of("agentgate-portal")));

    @Test
    @DisplayName("scopes as a JSON array, as Spring Authorization Server issues them, are read one by one")
    void arrayScopes() {
        Caller caller = source.fromJwt(jwt("mcp-client", List.of("tickets:read", "tickets:write")))
                .orElseThrow();
        assertThat(caller.scopes()).containsExactlyInAnyOrder("tickets:read", "tickets:write");
        assertThat(caller.type()).isEqualTo(ActorType.AGENT);
    }

    @Test
    @DisplayName("scopes as a space-separated string (RFC 9068) are read too; none or blank means no scopes")
    void stringScopes() {
        assertThat(source.fromJwt(jwt("agentgate-portal", " tickets:read  tickets:assign "))
                        .orElseThrow()
                        .scopes())
                .containsExactlyInAnyOrder("tickets:read", "tickets:assign");
        assertThat(source.fromJwt(jwt("agentgate-portal", "  ")).orElseThrow().scopes())
                .isEmpty();
        assertThat(source.fromJwt(jwt("agentgate-portal", null)).orElseThrow().scopes())
                .isEmpty();
        assertThat(source.fromJwt(jwt("agentgate-portal", 42)).orElseThrow().type())
                .isEqualTo(ActorType.HUMAN);
    }

    private static Jwt jwt(String clientId, Object scope) {
        Jwt.Builder builder = Jwt.withTokenValue("t")
                .header("alg", "RS256")
                .subject(USER)
                .claim("tenant_id", TENANT)
                .claim("client_id", clientId)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60));
        if (scope != null) {
            builder.claim("scope", scope);
        }
        return builder.build();
    }
}

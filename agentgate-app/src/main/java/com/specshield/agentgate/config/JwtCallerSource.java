package com.specshield.agentgate.config;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.web.CallerSource;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * The caller behind a validated bearer token. Claims used:
 *
 * <ul>
 *   <li>{@code tenant_id}: the tenant (UUID); {@code sub}: the user (UUID) the token acts for;
 *   <li>{@code client_id}: the OAuth client. Only the first-party clients in {@code agentgate.security.human-client-ids}
 *       (the portal) make a HUMAN caller; every other client is an AGENT acting for the user;
 *   <li>{@code scope}: the granted scopes.
 * </ul>
 *
 * <p>The role is not read from the token: it comes from the directory. A token without a tenant user (for example a
 * client-credentials token) yields no caller, and the ticket API answers 403. The authorization server issues these
 * claims (auth-server: AccessTokenCustomizer).
 */
@Component
@EnableConfigurationProperties(JwtCallerSource.Properties.class)
public class JwtCallerSource implements CallerSource {

    public static final String TENANT_CLAIM = "tenant_id";
    public static final String CLIENT_CLAIM = "client_id";

    private final Set<String> humanClients;

    public JwtCallerSource(Properties properties) {
        this.humanClients = Set.copyOf(properties.humanClientIds());
    }

    @Override
    public Optional<Caller> current(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return Optional.empty();
        }
        return fromJwt(token.getToken());
    }

    Optional<Caller> fromJwt(Jwt jwt) {
        Optional<UUID> tenant = uuid(jwt.getClaimAsString(TENANT_CLAIM));
        Optional<UUID> user = uuid(jwt.getSubject());
        String client = jwt.getClaimAsString(CLIENT_CLAIM);
        if (tenant.isEmpty() || user.isEmpty() || client == null || client.isBlank()) {
            return Optional.empty();
        }
        ActorType type = humanClients.contains(client) ? ActorType.HUMAN : ActorType.AGENT;
        return Optional.of(new Caller(tenant.get(), user.get(), type, client, scopes(jwt)));
    }

    /**
     * The {@code scope} claim as a set. RFC 9068 makes it a space-separated string; Spring Authorization Server issues a
     * JSON array. Both are accepted: reading the array as a string gave "[a, b]" and no scope ever matched.
     */
    static Set<String> scopes(Jwt jwt) {
        Object claim = jwt.getClaims().get("scope");
        if (claim instanceof java.util.Collection<?> values) {
            return values.stream()
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
        }
        if (!(claim instanceof String scope) || scope.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(scope.trim().split("\\s+")).collect(Collectors.toUnmodifiableSet());
    }

    private static Optional<UUID> uuid(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** @param humanClientIds OAuth clients that are first-party human interfaces (the portal). */
    @ConfigurationProperties("agentgate.security")
    public record Properties(List<String> humanClientIds) {
        public Properties {
            humanClientIds = humanClientIds == null ? List.of() : List.copyOf(humanClientIds);
        }
    }
}

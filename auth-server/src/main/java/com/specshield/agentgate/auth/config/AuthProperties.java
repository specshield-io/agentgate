package com.specshield.agentgate.auth.config;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the AgentGate authorization server ({@code agentgate.auth.*}).
 *
 * @param resources the protected resources tokens can be issued for (RFC 8707 resource indicators)
 * @param demoPassword the password of every demo persona; shown on the login page (demo only)
 * @param playgroundClientSecret the playground backend's client secret ({@code {bcrypt}} hash in prod)
 * @param portalRedirectUris where the portal may receive authorization codes
 * @param accessTokenTtl lifetime of access tokens
 * @param refreshTokenTtl absolute lifetime of a refresh token chain (not extended by rotation)
 * @param keys signing key rotation
 * @param dynamicClients Dynamic Client Registration (RFC 7591)
 * @param clientMetadataDocuments OAuth Client ID Metadata Documents
 */
@ConfigurationProperties("agentgate.auth")
public record AuthProperties(
        Resources resources,
        String demoPassword,
        String playgroundClientSecret,
        List<String> portalRedirectUris,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Keys keys,
        DynamicClients dynamicClients,
        ClientMetadataDocuments clientMetadataDocuments) {

    public AuthProperties {
        Objects.requireNonNull(resources, "agentgate.auth.resources");
        portalRedirectUris = portalRedirectUris == null ? List.of() : List.copyOf(portalRedirectUris);
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(10) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofHours(8) : refreshTokenTtl;
        keys = keys == null ? new Keys(null, null) : keys;
        dynamicClients = dynamicClients == null ? new DynamicClients(true, 0) : dynamicClients;
        clientMetadataDocuments = clientMetadataDocuments == null
                ? new ClientMetadataDocuments(true, null, null, 0, 0)
                : clientMetadataDocuments;
    }

    /** The origins (scheme://host[:port]) of the portal redirect URIs: the browsers allowed to call the token endpoint. */
    public List<String> portalOrigins() {
        return portalRedirectUris.stream()
                .map(AuthProperties::origin)
                .distinct()
                .toList();
    }

    /** Where the portal may be sent after signing out (OpenID Connect RP-initiated logout): {@code <origin>/signed-out}. */
    public List<String> portalPostLogoutRedirectUris() {
        return portalOrigins().stream().map(o -> o + "/signed-out").toList();
    }

    static String origin(String url) {
        java.net.URI uri = java.net.URI.create(url);
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }

    /** @param mcp the MCP endpoint, e.g. https://agentgate.labs.specshield.example/mcp; @param api the REST API */
    public record Resources(String mcp, String api) {
        public Resources {
            Objects.requireNonNull(mcp, "agentgate.auth.resources.mcp");
            Objects.requireNonNull(api, "agentgate.auth.resources.api");
        }
    }

    /** @param rotation how often a new signing key is created; @param retention how long a retired key stays published */
    public record Keys(Duration rotation, Duration retention) {
        public Keys {
            rotation = rotation == null ? Duration.ofHours(24) : rotation;
            retention = retention == null ? Duration.ofHours(1) : retention;
        }
    }

    /** @param enabled open registration at /oauth2/register; @param max registrations kept (oldest evicted) */
    public record DynamicClients(boolean enabled, int max) {
        public DynamicClients {
            max = max <= 0 ? 500 : max;
        }
    }

    /**
     * @param enabled accept https URLs as client ids and fetch their metadata documents
     * @param cacheTtl upper bound for caching a fetched document
     * @param timeout connect and read timeout of a fetch
     * @param maxBytes largest document accepted
     * @param maxCached documents kept in the cache
     */
    public record ClientMetadataDocuments(
            boolean enabled, Duration cacheTtl, Duration timeout, int maxBytes, int maxCached) {
        public ClientMetadataDocuments {
            cacheTtl = cacheTtl == null ? Duration.ofMinutes(10) : cacheTtl;
            timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
            maxBytes = maxBytes <= 0 ? 5 * 1024 : maxBytes;
            maxCached = maxCached <= 0 ? 500 : maxCached;
        }
    }
}

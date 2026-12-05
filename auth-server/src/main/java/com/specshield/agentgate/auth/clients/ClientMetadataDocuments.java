package com.specshield.agentgate.auth.clients;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * OAuth Client ID Metadata Documents, the registration method the MCP 2025-11-25 revision recommends: the client id is
 * an https URL, and the document at that URL describes the client. Validation follows the MCP authorization spec:
 *
 * <ul>
 *   <li>the client id is an https URL with a path, without fragment, credentials or query;
 *   <li>the document is a JSON object whose {@code client_id} equals the URL exactly, with {@code client_name} and
 *       {@code redirect_uris};
 *   <li>redirect URIs are https, http on a loopback host (native apps) or a private-use scheme; never javascript, data,
 *       file and the like;
 *   <li>only public clients ({@code token_endpoint_auth_method} absent or {@code none}) using the authorization code
 *       grant.
 * </ul>
 *
 * <p>Documents are cached for their Cache-Control max-age (at least 30 seconds, at most the configured TTL); failed
 * fetches are remembered for 30 seconds. The resulting client gets {@link ClientPolicy#mcpClient} (consent, PKCE, MCP
 * resource only).
 */
public class ClientMetadataDocuments {

    static final Duration MIN_TTL = Duration.ofSeconds(30);
    static final int MAX_REDIRECT_URIS = 10;
    static final int MAX_NAME = 100;
    private static final Set<String> FORBIDDEN_SCHEMES =
            Set.of("javascript", "data", "file", "vbscript", "about", "blob", "ftp", "ws", "wss");

    private static final Logger log = LoggerFactory.getLogger(ClientMetadataDocuments.class);

    private final MetadataFetcher fetcher;
    private final ClientPolicy policy;
    private final AuthProperties.ClientMetadataDocuments settings;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Map<String, Cached> cache;

    private record Cached(Optional<RegisteredClient> client, Instant expiresAt) {}

    public ClientMetadataDocuments(
            MetadataFetcher fetcher,
            ClientPolicy policy,
            AuthProperties.ClientMetadataDocuments settings,
            Clock clock) {
        this.fetcher = fetcher;
        this.policy = policy;
        this.settings = settings;
        this.clock = clock;
        int max = settings.maxCached();
        this.cache = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
                return size() > max;
            }
        };
    }

    /** True if the client id has the shape of a metadata document URL. */
    public static boolean isMetadataUrl(String clientId) {
        if (clientId == null || clientId.length() > 2048 || !clientId.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = new URI(clientId);
            return uri.getHost() != null
                    && uri.getRawUserInfo() == null
                    && uri.getRawFragment() == null
                    && uri.getRawQuery() == null
                    && uri.getRawPath() != null
                    && uri.getRawPath().length() > 1;
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    public Optional<RegisteredClient> resolve(String clientId) {
        if (!isMetadataUrl(clientId)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        synchronized (cache) {
            Cached cached = cache.get(clientId);
            if (cached != null && cached.expiresAt().isAfter(now)) {
                return cached.client();
            }
        }
        Cached entry = load(clientId, now);
        synchronized (cache) {
            cache.put(clientId, entry);
        }
        return entry.client();
    }

    private Cached load(String clientId, Instant now) {
        try {
            MetadataFetcher.Fetched fetched = fetcher.fetch(URI.create(clientId));
            RegisteredClient client = toClient(clientId, json.readTree(fetched.body()));
            Duration ttl = fetched.maxAge().orElse(settings.cacheTtl());
            ttl = ttl.compareTo(MIN_TTL) < 0
                    ? MIN_TTL
                    : ttl.compareTo(settings.cacheTtl()) > 0 ? settings.cacheTtl() : ttl;
            return new Cached(Optional.of(client), now.plus(ttl));
        } catch (java.io.IOException | RuntimeException e) {
            log.warn(
                    "client metadata document from host {} rejected: {}",
                    loggable(URI.create(clientId).getHost()),
                    e.getClass().getSimpleName());
            return new Cached(Optional.empty(), now.plus(MIN_TTL));
        }
    }

    RegisteredClient toClient(String clientId, JsonNode doc) {
        if (doc == null || !doc.isObject()) {
            throw new InvalidMetadataException("not a JSON object");
        }
        if (!clientId.equals(text(doc, "client_id"))) {
            throw new InvalidMetadataException("client_id does not match the document URL");
        }
        String name = text(doc, "client_name");
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME) {
            throw new InvalidMetadataException("client_name missing or too long");
        }
        JsonNode redirects = doc.get("redirect_uris");
        if (redirects == null || !redirects.isArray() || redirects.isEmpty() || redirects.size() > MAX_REDIRECT_URIS) {
            throw new InvalidMetadataException("redirect_uris missing or invalid");
        }
        List<String> redirectUris = new ArrayList<>();
        for (JsonNode node : redirects) {
            if (!node.isString() || !isAcceptableRedirect(node.asString())) {
                throw new InvalidMetadataException("unacceptable redirect URI");
            }
            redirectUris.add(node.asString());
        }
        String authMethod = text(doc, "token_endpoint_auth_method");
        if (authMethod != null && !"none".equals(authMethod)) {
            throw new InvalidMetadataException("only public clients (token_endpoint_auth_method none) are supported");
        }
        if (!listAbsentOrContains(doc, "grant_types", "authorization_code")
                || !listAbsentOrContains(doc, "response_types", "code")) {
            throw new InvalidMetadataException("the authorization code grant is required");
        }
        RegisteredClient requested = ClientPolicy.newMcpClient(clientId, clientId)
                .clientName(name.strip())
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUris(uris -> uris.addAll(redirectUris))
                .build();
        return policy.mcpClient(requested);
    }

    /** https anywhere; http only to a loopback host; otherwise a private-use scheme (RFC 8252) that is not dangerous. */
    static boolean isAcceptableRedirect(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
            if (scheme == null || uri.getRawFragment() != null) {
                return false;
            }
            if (scheme.equals("https")) {
                return uri.getHost() != null;
            }
            if (scheme.equals("http")) {
                return isLoopback(uri.getHost());
            }
            return !FORBIDDEN_SCHEMES.contains(scheme) && scheme.matches("[a-z][a-z0-9+.-]*");
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /** A host name safe to log: only letters, digits, dots and hyphens, at most 100 characters. */
    static String loggable(String host) {
        String safe = host == null ? "" : host.replaceAll("[^A-Za-z0-9.-]", "?");
        return safe.length() > 100 ? safe.substring(0, 100) : safe;
    }

    static boolean isLoopback(String host) {
        return "localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
    }

    private static boolean listAbsentOrContains(JsonNode doc, String field, String value) {
        JsonNode node = doc.get(field);
        if (node == null) {
            return true;
        }
        if (!node.isArray()) {
            return false;
        }
        for (JsonNode item : node) {
            if (value.equals(item.asString())) {
                return true;
            }
        }
        return false;
    }

    private static String text(JsonNode doc, String field) {
        JsonNode node = doc.get(field);
        return node != null && node.isString() ? node.asString() : null;
    }

    static final class InvalidMetadataException extends RuntimeException {
        InvalidMetadataException(String message) {
            super(message);
        }
    }
}

package com.specshield.agentgate.auth.clients;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;

/**
 * How AgentGate's clients are set up. Every client is limited to the resources it may get tokens for (RFC 8707), to
 * the three ticket scopes, and to JWT access tokens of 10 minutes with rotating refresh tokens.
 *
 * <ul>
 *   <li>{@value #PORTAL}: the first-party portal. Public client, authorization code + PKCE, no consent screen, tokens
 *       for the REST API only. Tokens from this client are HUMAN (resource server: {@code human-client-ids}).
 *   <li>{@value #PLAYGROUND}: the playground backend. Confidential, client credentials, tokens for the MCP endpoint
 *       with read and write scopes only (no assign), acting for the demo-public tenant's staff user (ADR 0008).
 *   <li>MCP clients (Claude, Cursor, MCP Inspector...), registered dynamically or by metadata document: authorization
 *       code + PKCE, consent required, tokens for the MCP endpoint only. Always AGENT.
 * </ul>
 */
@Component
public class ClientPolicy {

    public static final String PORTAL = "agentgate-portal";
    public static final String PLAYGROUND = "agentgate-playground";

    /** The playground's agent may read and write but never assign: canned task 4 shows the refusal. */
    public static final Set<String> PLAYGROUND_SCOPES = Set.of(Scopes.READ, Scopes.WRITE);

    /** Client setting: the resource identifiers the client may request tokens for. */
    public static final String ALLOWED_RESOURCES = "settings.client.agentgate.allowed-resources";

    private final AuthProperties properties;

    public ClientPolicy(AuthProperties properties) {
        this.properties = properties;
    }

    public RegisteredClient portal() {
        return RegisteredClient.withId(PORTAL)
                .clientId(PORTAL)
                .clientName("AgentGate portal")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUris(uris -> uris.addAll(properties.portalRedirectUris()))
                .postLogoutRedirectUris(uris -> uris.addAll(properties.portalPostLogoutRedirectUris()))
                // openid: an ID token, so the portal can end the sign-in session when switching persona.
                .scope(OidcScopes.OPENID)
                .scopes(s -> s.addAll(Scopes.ALL))
                .clientSettings(
                        clientSettings(false, Set.of(properties.resources().api())))
                .tokenSettings(tokenSettings())
                .build();
    }

    public RegisteredClient playground(String encodedSecret) {
        return RegisteredClient.withId(PLAYGROUND)
                .clientId(PLAYGROUND)
                .clientName("AgentGate playground backend")
                .clientSecret(encodedSecret)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scopes(s -> s.addAll(PLAYGROUND_SCOPES))
                .clientSettings(
                        clientSettings(false, Set.of(properties.resources().mcp())))
                .tokenSettings(tokenSettings())
                .build();
    }

    /**
     * Applies the MCP client policy to a client that registered itself or was read from a metadata document: only
     * authorization code (+ refresh), PKCE and consent always, ticket scopes only, tokens for the MCP endpoint only.
     */
    public RegisteredClient mcpClient(RegisteredClient requested) {
        Set<String> scopes = new HashSet<>(requested.getScopes());
        scopes.retainAll(Scopes.ALL);
        if (scopes.isEmpty()) {
            scopes.addAll(Scopes.ALL);
        }
        return RegisteredClient.from(requested)
                .authorizationGrantTypes(types -> {
                    types.clear();
                    types.add(AuthorizationGrantType.AUTHORIZATION_CODE);
                    types.add(AuthorizationGrantType.REFRESH_TOKEN);
                })
                .scopes(s -> {
                    s.clear();
                    s.addAll(scopes);
                })
                .clientSettings(
                        clientSettings(true, Set.of(properties.resources().mcp())))
                .tokenSettings(tokenSettings())
                .build();
    }

    /** A new, empty registration for an MCP client with a generated id (used for metadata documents). */
    public static RegisteredClient.Builder newMcpClient(String id, String clientId) {
        return RegisteredClient.withId(id == null ? UUID.randomUUID().toString() : id)
                .clientId(clientId);
    }

    @SuppressWarnings("unchecked")
    public static Set<String> allowedResources(RegisteredClient client) {
        Object value = client.getClientSettings().getSetting(ALLOWED_RESOURCES);
        return value instanceof Collection<?> c ? Set.copyOf((Collection<String>) c) : Set.of();
    }

    private static ClientSettings clientSettings(boolean consent, Set<String> resources) {
        return ClientSettings.builder()
                .requireProofKey(true)
                .requireAuthorizationConsent(consent)
                .setting(ALLOWED_RESOURCES, Set.copyOf(resources))
                .build();
    }

    private TokenSettings tokenSettings() {
        return TokenSettings.builder()
                .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
                .accessTokenTimeToLive(properties.accessTokenTtl())
                .refreshTokenTimeToLive(properties.refreshTokenTtl())
                .reuseRefreshTokens(false)
                .build();
    }
}

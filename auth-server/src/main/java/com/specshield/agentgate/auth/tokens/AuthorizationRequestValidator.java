package com.specshield.agentgate.auth.tokens;

import java.util.function.Consumer;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

/**
 * Checks an authorization request before anyone signs in:
 *
 * <ol>
 *   <li>the client may use the authorization code grant at all (otherwise 400 {@code unauthorized_client}; without this
 *       check, a client with no redirect URIs, such as the client-credentials playground, made the default redirect
 *       check fail with a 500);
 *   <li>Spring Authorization Server's defaults (redirect URI, scopes, PKCE, prompt);
 *   <li>exactly one allowed {@code resource} (RFC 8707), else {@code invalid_target} back to the client.
 * </ol>
 */
public class AuthorizationRequestValidator implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

    private final Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> defaults =
            new OAuth2AuthorizationCodeRequestAuthenticationValidator();

    @Override
    public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        RegisteredClient client = context.getRegisteredClient();
        if (!client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE)) {
            throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                    new OAuth2Error(OAuth2ErrorCodes.UNAUTHORIZED_CLIENT), withoutRedirect(request));
        }
        defaults.accept(context);
        try {
            ResourceIndicators.required(request.getAdditionalParameters(), client);
        } catch (ResourceIndicators.InvalidTargetException e) {
            throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                    ResourceIndicators.error(e.getMessage()), request);
        }
    }

    /** The error is shown here (400), not sent to a redirect URI the client never registered. */
    private static OAuth2AuthorizationCodeRequestAuthenticationToken withoutRedirect(
            OAuth2AuthorizationCodeRequestAuthenticationToken request) {
        return new OAuth2AuthorizationCodeRequestAuthenticationToken(
                request.getAuthorizationUri(),
                request.getClientId(),
                (org.springframework.security.core.Authentication) request.getPrincipal(),
                null,
                request.getState(),
                request.getScopes(),
                request.getAdditionalParameters());
    }
}

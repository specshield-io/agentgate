package com.specshield.agentgate.auth.clients;

import java.util.List;
import java.util.function.Consumer;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationToken;

/**
 * Dynamic Client Registration (RFC 7591) applies the same redirect URI rule as Client ID Metadata Documents: https, http
 * only to a loopback host (native apps, RFC 8252), or a private-use scheme that is not dangerous; never a fragment. The
 * MCP authorization specification requires redirect URIs to be localhost or https. Spring's default registration
 * validator refuses {@code javascript:} and {@code data:} but accepts plain http to any host.
 */
public final class RegistrationRedirectUris implements Consumer<OAuth2ClientRegistrationAuthenticationContext> {

    static final String INVALID_REDIRECT_URI = "invalid_redirect_uri";

    @Override
    public void accept(OAuth2ClientRegistrationAuthenticationContext context) {
        OAuth2ClientRegistrationAuthenticationToken token = context.getAuthentication();
        List<String> redirectUris = token.getClientRegistration().getRedirectUris();
        if (redirectUris == null) {
            return; // presence is checked by Spring's default validator, which runs first
        }
        for (String uri : redirectUris) {
            if (!ClientMetadataDocuments.isAcceptableRedirect(uri)) {
                throw new OAuth2AuthenticationException(new OAuth2Error(
                        INVALID_REDIRECT_URI,
                        "redirect_uris must be https, http on a loopback host, or a private-use scheme",
                        null));
            }
        }
    }
}

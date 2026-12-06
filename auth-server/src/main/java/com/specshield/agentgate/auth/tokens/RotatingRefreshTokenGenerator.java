package com.specshield.agentgate.auth.tokens;

import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.keygen.StringKeyGenerator;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

/**
 * Opaque refresh tokens, also for public clients (the portal and MCP clients), which Spring Authorization Server does
 * not issue by default. OAuth 2.1 allows that when refresh tokens rotate: every client has {@code reuseRefreshTokens}
 * off, so each use returns a new refresh token and the old one stops working.
 *
 * <p>The lifetime is absolute: a rotated token keeps the expiry of the token it replaces, so a chain ends
 * {@code refreshTokenTimeToLive} (8 hours) after sign-in.
 */
public class RotatingRefreshTokenGenerator implements OAuth2TokenGenerator<OAuth2RefreshToken> {

    private final StringKeyGenerator tokens =
            new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), 96);
    private final Clock clock;

    public RotatingRefreshTokenGenerator(Clock clock) {
        this.clock = clock;
    }

    @Override
    public OAuth2RefreshToken generate(OAuth2TokenContext context) {
        if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())
                || !context.getRegisteredClient()
                        .getAuthorizationGrantTypes()
                        .contains(AuthorizationGrantType.REFRESH_TOKEN)) {
            return null;
        }
        Instant issuedAt = clock.instant();
        Instant expiresAt =
                issuedAt.plus(context.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive());
        OAuth2Authorization authorization = context.getAuthorization();
        if (AuthorizationGrantType.REFRESH_TOKEN.equals(context.getAuthorizationGrantType())
                && authorization != null
                && authorization.getRefreshToken() != null
                && authorization.getRefreshToken().getToken().getExpiresAt() != null) {
            expiresAt = authorization.getRefreshToken().getToken().getExpiresAt();
        }
        return new OAuth2RefreshToken(tokens.generateKey(), issuedAt, expiresAt);
    }
}

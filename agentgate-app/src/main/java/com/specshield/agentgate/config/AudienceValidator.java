package com.specshield.agentgate.config;

import java.util.List;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Accepts a token only if its audience is exactly this resource: one {@code aud} value, equal to the resource URL as a
 * string (no prefix match, no extra audiences). A token issued for the other resource, or for anything else, is
 * rejected, so a token can never be passed through from one service to another (MCP authorization, RFC 8707).
 */
final class AudienceValidator implements OAuth2TokenValidator<Jwt> {

    private final String resource;

    AudienceValidator(String resource) {
        this.resource = resource;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        List<String> audience = jwt.getAudience();
        if (audience != null && audience.size() == 1 && resource.equals(audience.getFirst())) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The token is not for this resource.", null));
    }
}

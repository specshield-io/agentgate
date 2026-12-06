package com.specshield.agentgate.auth.tokens;

import com.specshield.agentgate.auth.clients.ClientPolicy;
import com.specshield.agentgate.auth.users.DemoPersonas;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationGrantAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

/**
 * Shapes every JWT the server signs.
 *
 * <ul>
 *   <li>{@code kid}: the current rotating key.
 *   <li>Access tokens: {@code aud} = the requested resource (RFC 8707; for refresh, the resource of the original
 *       authorization, and a different one is refused); {@code client_id}; for a person, {@code sub} = their user id
 *       and {@code tenant_id} (the claims the resource server maps to a caller, ADR 0003); for the playground's client
 *       credentials, the demo-public tenant's staff user (ADR 0008).
 * </ul>
 */
public class AccessTokenCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    public static final String TENANT_CLAIM = "tenant_id";
    public static final String CLIENT_CLAIM = "client_id";

    private final RotatingJwks keys;

    public AccessTokenCustomizer(RotatingJwks keys) {
        this.keys = keys;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        context.getJwsHeader().keyId(keys.currentKeyId());
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        String resource;
        try {
            resource = resource(context);
        } catch (ResourceIndicators.InvalidTargetException e) {
            throw new OAuth2AuthenticationException(ResourceIndicators.error(e.getMessage()));
        }
        context.getClaims()
                .audience(List.of(resource))
                .claim(CLIENT_CLAIM, context.getRegisteredClient().getClientId());

        Authentication principal = context.getPrincipal();
        if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
            if (ClientPolicy.PLAYGROUND.equals(context.getRegisteredClient().getClientId())) {
                // The playground acts for the public demo tenant's staff user, never a real company (ADR 0008).
                context.getClaims()
                        .subject(DemoPersonas.DEMO_PUBLIC_OPERATOR.toString())
                        .claim(TENANT_CLAIM, DemoPersonas.DEMO_PUBLIC.toString());
            }
        } else {
            DemoPersonas.byUsername(principal.getName())
                    .ifPresent(p -> context.getClaims()
                            .subject(p.userId().toString())
                            .claim(TENANT_CLAIM, p.tenantId().toString()));
        }
    }

    private static String resource(JwtEncodingContext context) {
        Map<String, Object> requested =
                context.getAuthorizationGrant() instanceof OAuth2AuthorizationGrantAuthenticationToken grant
                        ? grant.getAdditionalParameters()
                        : Map.of();
        AuthorizationGrantType type = context.getAuthorizationGrantType();
        if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(type)) {
            return ResourceIndicators.required(requested, context.getRegisteredClient());
        }
        // Authorization code and refresh: the resource fixed at authorization time; a token request may repeat it.
        String authorized = authorizedResource(context.getAuthorization(), context);
        String inRequest = ResourceIndicators.single(requested);
        if (inRequest != null && !inRequest.equals(authorized)) {
            throw new ResourceIndicators.InvalidTargetException(
                    "The token request names a different resource than the authorization.");
        }
        return authorized;
    }

    private static String authorizedResource(OAuth2Authorization authorization, JwtEncodingContext context) {
        Objects.requireNonNull(authorization, "authorization");
        OAuth2AuthorizationRequest request = authorization.getAttribute(OAuth2AuthorizationRequest.class.getName());
        Map<String, Object> parameters = request == null ? Map.of() : request.getAdditionalParameters();
        return ResourceIndicators.required(parameters, context.getRegisteredClient());
    }
}

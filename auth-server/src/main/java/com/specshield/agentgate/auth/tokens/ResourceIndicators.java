package com.specshield.agentgate.auth.tokens;

import com.specshield.agentgate.auth.clients.ClientPolicy;
import java.util.Map;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

/**
 * RFC 8707 resource indicators. Every authorization and token request must name exactly one resource the client is
 * allowed to get tokens for; the access token's audience is that resource. Requests without one, with several, or for
 * any other resource fail with {@code invalid_target}.
 */
public final class ResourceIndicators {

    public static final String PARAMETER = "resource";
    public static final String INVALID_TARGET = "invalid_target";
    static final String SPEC = "https://www.rfc-editor.org/rfc/rfc8707#section-2";

    private ResourceIndicators() {}

    /** The single resource in the request parameters; null when absent. Several values are refused. */
    public static String single(Map<String, Object> parameters) {
        Object value = parameters == null ? null : parameters.get(PARAMETER);
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof String[] values && values.length == 1) {
            return values[0];
        }
        throw new InvalidTargetException("Exactly one resource parameter is supported.");
    }

    /** The resource, required, and allowed for the client. */
    public static String required(Map<String, Object> parameters, RegisteredClient client) {
        String resource = single(parameters);
        if (resource == null || resource.isBlank()) {
            throw new InvalidTargetException("The resource parameter (RFC 8707) is required.");
        }
        if (!ClientPolicy.allowedResources(client).contains(resource)) {
            throw new InvalidTargetException("This client may not request tokens for that resource.");
        }
        return resource;
    }

    public static OAuth2Error error(String description) {
        return new OAuth2Error(INVALID_TARGET, description, SPEC);
    }

    public static final class InvalidTargetException extends RuntimeException {
        InvalidTargetException(String message) {
            super(message);
        }
    }
}

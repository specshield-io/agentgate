package com.specshield.agentgate.web;

import java.net.URI;

/**
 * Stable RFC 9457 problem type identifiers. They are URNs on purpose: they identify an error kind without pointing at a
 * web page that does not exist. Clients branch on {@code type}, never on {@code title} or {@code detail}. Add a constant
 * for a new error kind; never reuse one for a different meaning.
 */
public final class ProblemTypes {

    public static final String PREFIX = "urn:agentgate:problem:";

    /** OpenAPI component describing these problems (registered by config.OpenApiConfig). */
    public static final String SCHEMA_NAME = "Problem";

    public static final String SCHEMA_REF = "#/components/schemas/" + SCHEMA_NAME;

    public static final URI VALIDATION = of("validation-error");
    public static final URI MALFORMED_REQUEST = of("malformed-request");
    public static final URI INVALID_PARAMETER = of("invalid-parameter");
    public static final URI MISSING_HEADER = of("missing-request-header");
    public static final URI UNAUTHORIZED = of("unauthorized");
    public static final URI FORBIDDEN = of("forbidden");
    public static final URI NOT_FOUND = of("not-found");
    public static final URI METHOD_NOT_ALLOWED = of("method-not-allowed");
    public static final URI NOT_ACCEPTABLE = of("not-acceptable");
    public static final URI UNSUPPORTED_MEDIA_TYPE = of("unsupported-media-type");
    public static final URI CONFLICT = of("conflict");
    /** The command is not allowed in the ticket's current status (or the ticket is closed). */
    public static final URI INVALID_STATE = of("invalid-state");
    /** The caller's copy of the ticket is outdated (optimistic locking). */
    public static final URI STALE_VERSION = of("stale-version");

    public static final URI ALREADY_DECIDED = of("already-decided");
    public static final URI INVALID_IDEMPOTENCY_KEY = of("invalid-idempotency-key");
    public static final URI IDEMPOTENCY_KEY_REUSE = of("idempotency-key-reuse");
    public static final URI IDEMPOTENCY_IN_PROGRESS = of("idempotency-in-progress");
    public static final URI PAYLOAD_TOO_LARGE = of("payload-too-large");
    public static final URI TOO_MANY_REQUESTS = of("too-many-requests");
    /** The playground spent its daily budget (B7): 429 until 00:00 UTC, with a link to the recorded run. */
    public static final URI PLAYGROUND_RESTING = of("playground-resting");
    /** The playground's human check (Cloudflare Turnstile) is missing or did not pass (B7). */
    public static final URI VERIFICATION_FAILED = of("verification-failed");
    /** The playground is switched off, or a service it needs (Turnstile, the token endpoint) did not answer (B7). */
    public static final URI SERVICE_UNAVAILABLE = of("service-unavailable");

    public static final URI INTERNAL_ERROR = of("internal-error");
    public static final URI HTTP_ERROR = of("http-error");

    private ProblemTypes() {}

    /** The type for a status that has no more specific kind. */
    public static URI forStatus(int status) {
        return switch (status) {
            case 400 -> MALFORMED_REQUEST;
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 409 -> CONFLICT;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 429 -> TOO_MANY_REQUESTS;
            default -> status >= 500 ? INTERNAL_ERROR : HTTP_ERROR;
        };
    }

    private static URI of(String slug) {
        return URI.create(PREFIX + slug);
    }
}

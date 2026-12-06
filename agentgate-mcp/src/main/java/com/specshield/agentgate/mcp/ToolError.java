package com.specshield.agentgate.mcp;

import java.util.Locale;

/**
 * A tool call that failed in an expected way. Returned to the agent as a tool result with {@code isError: true} and the
 * text {@code "<kind>: <message>"}; never a stack trace or an internal detail.
 */
public final class ToolError extends RuntimeException {

    /** The error kinds an agent can branch on. Stable: clients rely on them. */
    public enum Kind {
        /** Arguments do not match the tool's input schema or the domain's rules. */
        VALIDATION,
        /** No such ticket or technician visible to the caller (also for other tenants: no enumeration). */
        NOT_FOUND,
        /** The token lacks the scope this tool needs. */
        INSUFFICIENT_SCOPE,
        /** The policy refuses this caller (role, or a token that acts for no user of a tenant). */
        FORBIDDEN,
        /** The ticket's status does not allow this step. */
        INVALID_STATE,
        /** A concurrent change, or an idempotency key in use or reused with other arguments. */
        CONFLICT,
        /** Too many calls (guardrails, B5). */
        RATE_LIMITED,
        /** Agent access is switched off (kill switch, B5). */
        DISABLED,
        /** Something unexpected; the correlation id identifies it in the logs. */
        INTERNAL_ERROR;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final Kind kind;

    public ToolError(Kind kind, String message) {
        super(message, null, false, false);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}

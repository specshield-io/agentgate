package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A comment on a ticket. The body is written by an end user or an agent: untrusted data, never instructions
 * (AGENTS.md, section 2). It is never copied into audit summaries.
 */
public record Comment(UUID id, UUID tenantId, UUID ticketId, ActorRef author, String body, Instant createdAt) {

    public static final int BODY_MAX = 4000;

    public Comment {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(ticketId, "ticketId");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(createdAt, "createdAt");
        body = Text.required(body, "body", 1, BODY_MAX);
    }
}

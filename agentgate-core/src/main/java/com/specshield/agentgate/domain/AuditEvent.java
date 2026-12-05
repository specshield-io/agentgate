package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One audited change. Append-only: once written it is never updated or deleted (the database enforces this).
 *
 * <p>{@code before} and {@code after} are short summaries of status and assignment only. They never contain text
 * written by users (titles, descriptions, notes, reasons), so the audit log cannot carry an injected instruction.
 */
public record AuditEvent(
        UUID tenantId,
        ActorRef actor,
        AuditAction action,
        UUID ticketId,
        String before,
        String after,
        String correlationId,
        Instant at) {

    public AuditEvent {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(ticketId, "ticketId");
        before = before == null ? "" : before;
        after = after == null ? "" : after;
        correlationId = Text.required(correlationId, "correlationId", 1, 64);
        Objects.requireNonNull(at, "at");
    }
}

package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of a workflow command: the changed ticket, the approval it created or decided (if any) and the audit
 * event that must be stored in the same transaction.
 */
public record TicketChange(Ticket ticket, Optional<Approval> approval, AuditEvent audit) {

    public TicketChange {
        Objects.requireNonNull(ticket, "ticket");
        Objects.requireNonNull(approval, "approval");
        Objects.requireNonNull(audit, "audit");
    }
}

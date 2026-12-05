package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A request to close a ticket, decided by a human supervisor. Agents may create one (request completion) but can never
 * decide one: {@link TicketPolicy#canDecideApproval} refuses them, and the database refuses a decision whose decider is
 * not HUMAN.
 *
 * @param note the requester's completion note (untrusted text, up to 1,000 characters)
 * @param decidedBy null while PENDING; always a HUMAN otherwise
 * @param reason the supervisor's reason; required when REJECTED
 */
public record Approval(
        UUID id,
        UUID tenantId,
        UUID ticketId,
        ActorRef requestedBy,
        Instant requestedAt,
        String note,
        ApprovalDecision decision,
        ActorRef decidedBy,
        Instant decidedAt,
        String reason,
        long version) {

    public static final int NOTE_MAX = 1_000;
    public static final int REASON_MAX = 1_000;

    public Approval {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(ticketId, "ticketId");
        Objects.requireNonNull(requestedBy, "requestedBy");
        Objects.requireNonNull(requestedAt, "requestedAt");
        note = Text.optional(note, "note", NOTE_MAX);
        Objects.requireNonNull(decision, "decision");
        reason = Text.optional(reason, "reason", REASON_MAX);
        if (decision == ApprovalDecision.PENDING) {
            if (decidedBy != null || decidedAt != null) {
                throw new IllegalArgumentException("a pending approval has no decision yet");
            }
        } else {
            Objects.requireNonNull(decidedBy, "decidedBy");
            Objects.requireNonNull(decidedAt, "decidedAt");
            if (decidedBy.type() != ActorType.HUMAN) {
                throw new IllegalArgumentException("only a human can decide an approval");
            }
        }
        if (decision == ApprovalDecision.REJECTED && reason.isEmpty()) {
            throw new IllegalArgumentException("reason is required to reject");
        }
    }

    static Approval pending(UUID id, Ticket ticket, Actor requester, String note, Instant at) {
        return new Approval(
                id,
                ticket.tenantId(),
                ticket.id(),
                requester.ref(),
                at,
                note,
                ApprovalDecision.PENDING,
                null,
                null,
                "",
                0);
    }

    Approval decide(ApprovalDecision outcome, Actor decider, String decisionReason, Instant at) {
        return new Approval(
                id,
                tenantId,
                ticketId,
                requestedBy,
                requestedAt,
                note,
                outcome,
                decider.ref(),
                at,
                decisionReason,
                version);
    }
}

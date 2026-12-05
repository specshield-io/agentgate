package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies commands to tickets. Each method checks the policy, then the state machine, and returns the changed ticket
 * with exactly one audit event recording who (HUMAN or AGENT, user and client) did it. Nothing here touches storage
 * or the clock: callers pass ids, the time and the correlation id.
 */
public final class TicketWorkflow {

    private TicketWorkflow() {}

    public static TicketChange create(
            UUID ticketId, TicketNumber number, NewTicket input, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canCreate(actor, actor.tenantId())) {
            throw new NotPermittedException("create ticket");
        }
        Ticket ticket = new Ticket(
                ticketId,
                actor.tenantId(),
                number,
                input.title(),
                input.description(),
                input.priority(),
                input.siteAddress(),
                actor.userId(),
                null,
                TicketStatus.NEW,
                0,
                at,
                at,
                actor.ref());
        return change(ticket, Optional.empty(), actor, AuditAction.TICKET_CREATED, "", at, correlationId);
    }

    public static TicketChange assign(
            Ticket ticket, Technician technician, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canAssign(actor, ticket)) {
            throw new NotPermittedException("assign technician");
        }
        if (!technician.tenantId().equals(ticket.tenantId())) {
            throw new IllegalArgumentException("technician not found");
        }
        TicketStatus next = TicketStateMachine.next(ticket.status(), TicketCommand.ASSIGN);
        Ticket changed = ticket.withTechnician(technician.id(), next, at);
        return change(
                changed, Optional.empty(), actor, AuditAction.TICKET_ASSIGNED, ticket.summary(), at, correlationId);
    }

    public static TicketChange start(Ticket ticket, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canStart(actor, ticket)) {
            throw new NotPermittedException("start work");
        }
        Ticket changed = ticket.withStatus(TicketStateMachine.next(ticket.status(), TicketCommand.START), at);
        return change(
                changed, Optional.empty(), actor, AuditAction.TICKET_STARTED, ticket.summary(), at, correlationId);
    }

    /** Creates a PENDING approval. The ticket waits in COMPLETION_REQUESTED; it is not closed. */
    public static TicketChange requestCompletion(
            Ticket ticket, UUID approvalId, String note, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canRequestCompletion(actor, ticket)) {
            throw new NotPermittedException("request completion");
        }
        Ticket changed =
                ticket.withStatus(TicketStateMachine.next(ticket.status(), TicketCommand.REQUEST_COMPLETION), at);
        Approval approval = Approval.pending(approvalId, ticket, actor, note, at);
        return change(
                changed,
                Optional.of(approval),
                actor,
                AuditAction.COMPLETION_REQUESTED,
                ticket.summary(),
                at,
                correlationId);
    }

    /** Closes the ticket. Only a HUMAN SUPERVISOR of the tenant may do this. */
    public static TicketChange approveCompletion(
            Ticket ticket, Approval approval, Actor actor, Instant at, String correlationId) {
        checkDecision(ticket, approval, actor);
        Ticket changed =
                ticket.withStatus(TicketStateMachine.next(ticket.status(), TicketCommand.APPROVE_COMPLETION), at);
        Approval decided = approval.decide(ApprovalDecision.APPROVED, actor, "", at);
        return change(
                changed,
                Optional.of(decided),
                actor,
                AuditAction.COMPLETION_APPROVED,
                ticket.summary(),
                at,
                correlationId);
    }

    /** Sends the ticket back to IN_PROGRESS with the supervisor's reason. */
    public static TicketChange rejectCompletion(
            Ticket ticket, Approval approval, String reason, Actor actor, Instant at, String correlationId) {
        checkDecision(ticket, approval, actor);
        if (reason == null || reason.isBlank()) {
            throw new InvalidInputException("reason is required to reject");
        }
        Ticket changed =
                ticket.withStatus(TicketStateMachine.next(ticket.status(), TicketCommand.REJECT_COMPLETION), at);
        Approval decided = approval.decide(ApprovalDecision.REJECTED, actor, reason, at);
        return change(
                changed,
                Optional.of(decided),
                actor,
                AuditAction.COMPLETION_REJECTED,
                ticket.summary(),
                at,
                correlationId);
    }

    public static TicketChange cancel(Ticket ticket, String reason, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canCancel(actor, ticket)) {
            throw new NotPermittedException("cancel ticket");
        }
        Text.optional(reason, "reason", Approval.REASON_MAX);
        Ticket changed = ticket.withStatus(TicketStateMachine.next(ticket.status(), TicketCommand.CANCEL), at);
        return change(
                changed, Optional.empty(), actor, AuditAction.TICKET_CANCELLED, ticket.summary(), at, correlationId);
    }

    /**
     * Adds a comment. Comments do not change the ticket; the audit event records that a comment was added (with the
     * ticket's status), never its text.
     */
    public static CommentAdded comment(
            Ticket ticket, UUID commentId, String body, Actor actor, Instant at, String correlationId) {
        if (!TicketPolicy.canComment(actor, ticket)) {
            throw new NotPermittedException("comment on ticket");
        }
        if (ticket.status().isFinal()) {
            throw new TicketClosedException();
        }
        Comment comment = new Comment(commentId, ticket.tenantId(), ticket.id(), actor.ref(), body, at);
        AuditEvent audit = new AuditEvent(
                ticket.tenantId(),
                actor.ref(),
                AuditAction.COMMENT_ADDED,
                ticket.id(),
                ticket.summary(),
                ticket.summary(),
                correlationId,
                at);
        return new CommentAdded(comment, audit);
    }

    private static void checkDecision(Ticket ticket, Approval approval, Actor actor) {
        if (!TicketPolicy.canDecideApproval(actor, approval)) {
            throw new NotPermittedException("decide approval");
        }
        if (!approval.ticketId().equals(ticket.id()) || !approval.tenantId().equals(ticket.tenantId())) {
            throw new IllegalArgumentException("approval does not belong to this ticket");
        }
        if (approval.decision() != ApprovalDecision.PENDING) {
            throw new ApprovalAlreadyDecidedException();
        }
    }

    private static TicketChange change(
            Ticket changed,
            Optional<Approval> approval,
            Actor actor,
            AuditAction action,
            String before,
            Instant at,
            String correlationId) {
        Objects.requireNonNull(at, "at");
        AuditEvent audit = new AuditEvent(
                changed.tenantId(), actor.ref(), action, changed.id(), before, changed.summary(), correlationId, at);
        return new TicketChange(changed, approval, audit);
    }
}

package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.NewTicket;
import com.specshield.agentgate.domain.Technician;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketChange;
import com.specshield.agentgate.domain.TicketNumber;
import com.specshield.agentgate.domain.TicketPolicy;
import com.specshield.agentgate.domain.TicketWorkflow;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ticket use cases for people (REST) and agents (MCP) alike. Every command loads the ticket within the caller's tenant,
 * applies {@link TicketWorkflow} and stores the ticket, any approval and the audit event in one transaction.
 *
 * <p>Deciding approvals is deliberately not here: it lives in {@link ApprovalService}, which agent-facing code must
 * never call.
 */
@Service
public class TicketService {

    private final TicketStore tickets;
    private final ApprovalStore approvals;
    private final AuditLog audit;
    private final Directory directory;
    private final Clock clock;

    public TicketService(
            TicketStore tickets, ApprovalStore approvals, AuditLog audit, Directory directory, Clock clock) {
        this.tickets = tickets;
        this.approvals = approvals;
        this.audit = audit;
        this.directory = directory;
        this.clock = clock;
    }

    @Transactional
    public Ticket create(Actor actor, NewTicket input) {
        TicketNumber number = tickets.nextNumber(actor.tenantId());
        return apply(TicketWorkflow.create(
                UUID.randomUUID(), number, input, actor, clock.instant(), CorrelationIds.current()));
    }

    @Transactional(readOnly = true)
    public Ticket get(Actor actor, UUID ticketId) {
        return visible(actor, ticketId);
    }

    @Transactional(readOnly = true)
    public Ticket get(Actor actor, TicketNumber number) {
        return tickets.findByNumber(actor.tenantId(), number)
                .filter(t -> TicketPolicy.canView(actor, t))
                .orElseThrow(() -> new NotFoundException("ticket"));
    }

    /** The tickets of the caller's tenant that the caller may see. */
    @Transactional(readOnly = true)
    public List<Ticket> list(Actor actor) {
        return tickets.list(actor.tenantId()).stream()
                .filter(t -> TicketPolicy.canView(actor, t))
                .toList();
    }

    @Transactional
    public Ticket assign(Actor actor, UUID ticketId, UUID technicianId) {
        Ticket ticket = visible(actor, ticketId);
        Technician technician = directory
                .technician(actor.tenantId(), technicianId)
                .orElseThrow(() -> new NotFoundException("technician"));
        return apply(TicketWorkflow.assign(ticket, technician, actor, clock.instant(), CorrelationIds.current()));
    }

    @Transactional
    public Ticket start(Actor actor, UUID ticketId) {
        Ticket ticket = visible(actor, ticketId);
        return apply(TicketWorkflow.start(ticket, actor, clock.instant(), CorrelationIds.current()));
    }

    /** Creates a PENDING approval for a human supervisor. The ticket is not closed. */
    @Transactional
    public Approval requestCompletion(Actor actor, UUID ticketId, String note) {
        Ticket ticket = visible(actor, ticketId);
        TicketChange change = TicketWorkflow.requestCompletion(
                ticket, UUID.randomUUID(), note, actor, clock.instant(), CorrelationIds.current());
        apply(change);
        return approvals.save(change.approval().orElseThrow());
    }

    @Transactional
    public Ticket cancel(Actor actor, UUID ticketId, String reason) {
        Ticket ticket = visible(actor, ticketId);
        return apply(TicketWorkflow.cancel(ticket, reason, actor, clock.instant(), CorrelationIds.current()));
    }

    private Ticket visible(Actor actor, UUID ticketId) {
        return tickets.find(actor.tenantId(), ticketId)
                .filter(t -> TicketPolicy.canView(actor, t))
                .orElseThrow(() -> new NotFoundException("ticket"));
    }

    private Ticket apply(TicketChange change) {
        Ticket saved = tickets.save(change.ticket());
        audit.append(change.audit());
        return saved;
    }
}

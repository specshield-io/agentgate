package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.Comment;
import com.specshield.agentgate.domain.CommentAdded;
import com.specshield.agentgate.domain.NewTicket;
import com.specshield.agentgate.domain.NotPermittedException;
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
 * <p>Commands take an optional {@code expectedVersion}: when given and the ticket has moved on, the command fails with
 * {@link StaleVersionException} and changes nothing.
 *
 * <p>Deciding approvals is deliberately not here: it lives in {@link ApprovalService}, which agent-facing code must
 * never call.
 */
@Service
public class TicketService {

    /** Upper bound for one CSV export. */
    public static final int MAX_EXPORT_ROWS = 10_000;

    private final TicketStore tickets;
    private final ApprovalStore approvals;
    private final CommentStore comments;
    private final AuditLog audit;
    private final Directory directory;
    private final Clock clock;

    public TicketService(
            TicketStore tickets,
            ApprovalStore approvals,
            CommentStore comments,
            AuditLog audit,
            Directory directory,
            Clock clock) {
        this.tickets = tickets;
        this.approvals = approvals;
        this.comments = comments;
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

    /** A page of the tickets the caller may see that match the filter. Requesters see only their own. */
    @Transactional(readOnly = true)
    public PageResult<Ticket> search(Actor actor, TicketFilter filter, PageQuery page) {
        return tickets.search(actor.tenantId(), filter, ownTicketsOnly(actor), page);
    }

    /** Every matching ticket of the tenant, up to {@value #MAX_EXPORT_ROWS}. Staff and supervisors only. */
    @Transactional(readOnly = true)
    public List<Ticket> export(Actor actor, TicketFilter filter) {
        if (!TicketPolicy.canExport(actor)) {
            throw new NotPermittedException("export tickets");
        }
        return tickets.export(actor.tenantId(), filter, MAX_EXPORT_ROWS);
    }

    @Transactional
    public Ticket assign(Actor actor, UUID ticketId, UUID technicianId, Long expectedVersion) {
        Ticket ticket = current(actor, ticketId, expectedVersion);
        Technician technician = directory
                .technician(actor.tenantId(), technicianId)
                .orElseThrow(() -> new NotFoundException("technician"));
        return apply(TicketWorkflow.assign(ticket, technician, actor, clock.instant(), CorrelationIds.current()));
    }

    @Transactional
    public Ticket start(Actor actor, UUID ticketId, Long expectedVersion) {
        Ticket ticket = current(actor, ticketId, expectedVersion);
        return apply(TicketWorkflow.start(ticket, actor, clock.instant(), CorrelationIds.current()));
    }

    /** Creates a PENDING approval for a human supervisor. The ticket is not closed. */
    @Transactional
    public Approval requestCompletion(Actor actor, UUID ticketId, String note, Long expectedVersion) {
        Ticket ticket = current(actor, ticketId, expectedVersion);
        TicketChange change = TicketWorkflow.requestCompletion(
                ticket, UUID.randomUUID(), note, actor, clock.instant(), CorrelationIds.current());
        apply(change);
        return approvals.save(change.approval().orElseThrow());
    }

    @Transactional
    public Ticket cancel(Actor actor, UUID ticketId, String reason, Long expectedVersion) {
        Ticket ticket = current(actor, ticketId, expectedVersion);
        return apply(TicketWorkflow.cancel(ticket, reason, actor, clock.instant(), CorrelationIds.current()));
    }

    @Transactional
    public Comment comment(Actor actor, UUID ticketId, String body) {
        Ticket ticket = visible(actor, ticketId);
        CommentAdded added = TicketWorkflow.comment(
                ticket, UUID.randomUUID(), body, actor, clock.instant(), CorrelationIds.current());
        Comment saved = comments.save(added.comment());
        audit.append(added.audit());
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Comment> comments(Actor actor, UUID ticketId) {
        Ticket ticket = visible(actor, ticketId);
        return comments.listForTicket(actor.tenantId(), ticket.id());
    }

    // Overloads without a version check. Transactional themselves: a call through `this` bypasses the proxy.

    @Transactional
    public Ticket assign(Actor actor, UUID ticketId, UUID technicianId) {
        return assign(actor, ticketId, technicianId, null);
    }

    @Transactional
    public Ticket start(Actor actor, UUID ticketId) {
        return start(actor, ticketId, null);
    }

    @Transactional
    public Approval requestCompletion(Actor actor, UUID ticketId, String note) {
        return requestCompletion(actor, ticketId, note, null);
    }

    @Transactional
    public Ticket cancel(Actor actor, UUID ticketId, String reason) {
        return cancel(actor, ticketId, reason, null);
    }

    static UUID ownTicketsOnly(Actor actor) {
        return actor.role().worksTickets() ? null : actor.userId();
    }

    private Ticket current(Actor actor, UUID ticketId, Long expectedVersion) {
        Ticket ticket = visible(actor, ticketId);
        if (expectedVersion != null && expectedVersion != ticket.version()) {
            throw new StaleVersionException();
        }
        return ticket;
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

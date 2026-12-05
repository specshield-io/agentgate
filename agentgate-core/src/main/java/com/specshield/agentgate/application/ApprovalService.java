package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketChange;
import com.specshield.agentgate.domain.TicketPolicy;
import com.specshield.agentgate.domain.TicketWorkflow;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Human decisions on completion approvals. Only a HUMAN SUPERVISOR may decide (checked by the domain policy, and again
 * by a database constraint). Agent-facing code (agentgate-mcp, the playground) must never depend on this class.
 */
@Service
public class ApprovalService {

    private final TicketStore tickets;
    private final ApprovalStore approvals;
    private final AuditLog audit;
    private final Clock clock;

    public ApprovalService(TicketStore tickets, ApprovalStore approvals, AuditLog audit, Clock clock) {
        this.tickets = tickets;
        this.approvals = approvals;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Approval> pending(Actor actor) {
        return list(actor, ApprovalDecision.PENDING);
    }

    /** The approvals of the caller's tenant with this decision, oldest request first. Human supervisors only. */
    @Transactional(readOnly = true)
    public List<Approval> list(Actor actor, ApprovalDecision decision) {
        if (!TicketPolicy.canListApprovals(actor)) {
            throw new NotPermittedException("list approvals");
        }
        return approvals.list(actor.tenantId(), decision);
    }

    @Transactional
    public Approval approve(Actor actor, UUID approvalId) {
        Approval approval = find(actor, approvalId);
        Ticket ticket = ticketOf(approval);
        return store(
                TicketWorkflow.approveCompletion(ticket, approval, actor, clock.instant(), CorrelationIds.current()));
    }

    @Transactional
    public Approval reject(Actor actor, UUID approvalId, String reason) {
        Approval approval = find(actor, approvalId);
        Ticket ticket = ticketOf(approval);
        return store(TicketWorkflow.rejectCompletion(
                ticket, approval, reason, actor, clock.instant(), CorrelationIds.current()));
    }

    private Approval find(Actor actor, UUID approvalId) {
        return approvals.find(actor.tenantId(), approvalId).orElseThrow(() -> new NotFoundException("approval"));
    }

    private Ticket ticketOf(Approval approval) {
        return tickets.find(approval.tenantId(), approval.ticketId())
                .orElseThrow(() -> new NotFoundException("ticket"));
    }

    private Approval store(TicketChange change) {
        tickets.save(change.ticket());
        Approval decided = approvals.save(change.approval().orElseThrow());
        audit.append(change.audit());
        return decided;
    }
}

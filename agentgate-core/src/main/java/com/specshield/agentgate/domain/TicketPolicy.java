package com.specshield.agentgate.domain;

/**
 * Who may do what. Pure functions over the actor and the target; the same rules apply to REST and MCP.
 *
 * <p>Every rule first requires the actor's tenant to equal the target's tenant. Agents get the rights of the user they
 * act for, except where a rule says HUMAN: agents never decide approvals and never cancel.
 */
public final class TicketPolicy {

    private TicketPolicy() {}

    /** Requesters see only tickets they raised; staff and supervisors see every ticket of their tenant. */
    public static boolean canView(Actor actor, Ticket ticket) {
        if (!sameTenant(actor, ticket)) {
            return false;
        }
        return actor.role().worksTickets() || ticket.requesterId().equals(actor.userId());
    }

    /** Anyone may raise a ticket in their own tenant. */
    public static boolean canCreate(Actor actor, java.util.UUID tenantId) {
        return actor.tenantId().equals(tenantId);
    }

    public static boolean canAssign(Actor actor, Ticket ticket) {
        return sameTenant(actor, ticket) && actor.role().worksTickets();
    }

    public static boolean canStart(Actor actor, Ticket ticket) {
        return sameTenant(actor, ticket) && actor.role().worksTickets();
    }

    public static boolean canRequestCompletion(Actor actor, Ticket ticket) {
        return sameTenant(actor, ticket) && actor.role().worksTickets();
    }

    /** The requester of the ticket or a supervisor, and only a human: an agent can never cancel. */
    public static boolean canCancel(Actor actor, Ticket ticket) {
        if (!sameTenant(actor, ticket) || !actor.isHuman()) {
            return false;
        }
        return actor.role() == Role.SUPERVISOR
                || (actor.role() == Role.REQUESTER && ticket.requesterId().equals(actor.userId()));
    }

    /** Only a HUMAN SUPERVISOR of the approval's tenant. An agent is refused whatever its role or scopes. */
    public static boolean canDecideApproval(Actor actor, Approval approval) {
        return actor.type().mayDecideApprovals()
                && actor.role() == Role.SUPERVISOR
                && actor.tenantId().equals(approval.tenantId());
    }

    private static boolean sameTenant(Actor actor, Ticket ticket) {
        return actor.tenantId().equals(ticket.tenantId());
    }
}

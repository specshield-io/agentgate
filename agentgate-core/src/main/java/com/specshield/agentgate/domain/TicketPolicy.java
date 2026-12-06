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

    /** Whoever may see the ticket may comment on it, people and agents alike. */
    public static boolean canComment(Actor actor, Ticket ticket) {
        return canView(actor, ticket);
    }

    /** Bulk export of the tenant's tickets: staff and supervisors. */
    public static boolean canExport(Actor actor) {
        return actor.role().worksTickets();
    }

    /** The tenant's technicians (names, skills, regions): the people who assign work, and agents acting for them. */
    public static boolean canSeeTechnicians(Actor actor) {
        return actor.role().worksTickets();
    }

    /**
     * The names and roles of the people of the tenant, to show who did what: staff and supervisors (and agents acting
     * for them). Requesters do not need the list: a ticket's history shows people and agents without user ids.
     */
    public static boolean canSeeColleagues(Actor actor) {
        return actor.role().worksTickets();
    }

    /** The audit trail of the tenant and its log of agent tool calls: supervisors. */
    public static boolean canReadAudit(Actor actor) {
        return actor.role() == Role.SUPERVISOR;
    }

    /** The approval queue: the people who can act on it, human supervisors. */
    public static boolean canListApprovals(Actor actor) {
        return actor.isHuman() && actor.role() == Role.SUPERVISOR;
    }

    /** Only a HUMAN SUPERVISOR of the approval's tenant. An agent is refused whatever its role or scopes. */
    public static boolean canDecideApproval(Actor actor, Approval approval) {
        return actor.type().mayDecideApprovals()
                && actor.role() == Role.SUPERVISOR
                && actor.tenantId().equals(approval.tenantId());
    }

    /** Whether AI agents may act for this tenant (the kill switch): read by supervisors. */
    public static boolean canReadAgentAccess(Actor actor) {
        return actor.role() == Role.SUPERVISOR;
    }

    /** Switching agent access on or off: a HUMAN SUPERVISOR only. An agent can never change what agents may do. */
    public static boolean canChangeAgentAccess(Actor actor) {
        return actor.isHuman() && actor.role() == Role.SUPERVISOR;
    }

    private static boolean sameTenant(Actor actor, Ticket ticket) {
        return actor.tenantId().equals(ticket.tenantId());
    }
}

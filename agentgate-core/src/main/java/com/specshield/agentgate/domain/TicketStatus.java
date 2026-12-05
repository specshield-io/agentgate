package com.specshield.agentgate.domain;

/** Ticket lifecycle. The allowed moves are in {@link TicketStateMachine}. */
public enum TicketStatus {
    NEW,
    ASSIGNED,
    IN_PROGRESS,
    COMPLETION_REQUESTED,
    CLOSED,
    CANCELLED;

    public boolean isFinal() {
        return this == CLOSED || this == CANCELLED;
    }
}

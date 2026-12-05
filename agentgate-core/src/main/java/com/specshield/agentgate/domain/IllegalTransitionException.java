package com.specshield.agentgate.domain;

/** The command is not allowed in the ticket's current status. */
public class IllegalTransitionException extends RuntimeException {

    private final TicketStatus from;
    private final TicketCommand command;

    public IllegalTransitionException(TicketStatus from, TicketCommand command) {
        super(command + " is not allowed when the ticket is " + from);
        this.from = from;
        this.command = command;
    }

    public TicketStatus from() {
        return from;
    }

    public TicketCommand command() {
        return command;
    }
}

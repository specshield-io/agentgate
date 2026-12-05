package com.specshield.agentgate.domain;

/** The ticket is CLOSED or CANCELLED and takes no more comments. */
public class TicketClosedException extends IllegalStateException {

    public TicketClosedException() {
        super("ticket is closed or cancelled");
    }
}

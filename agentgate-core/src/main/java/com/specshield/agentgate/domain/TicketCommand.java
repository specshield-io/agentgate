package com.specshield.agentgate.domain;

/** Commands that move a ticket between statuses. */
public enum TicketCommand {
    ASSIGN,
    START,
    REQUEST_COMPLETION,
    APPROVE_COMPLETION,
    REJECT_COMPLETION,
    CANCEL
}

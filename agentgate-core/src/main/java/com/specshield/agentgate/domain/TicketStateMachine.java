package com.specshield.agentgate.domain;

import java.util.Map;
import java.util.Optional;

/**
 * The only allowed status changes:
 *
 * <pre>
 * NEW --ASSIGN--> ASSIGNED --START--> IN_PROGRESS --REQUEST_COMPLETION--> COMPLETION_REQUESTED --APPROVE--> CLOSED
 *                                          ^------------------REJECT_COMPLETION------------------'
 * NEW, ASSIGNED --CANCEL--> CANCELLED
 * </pre>
 *
 * Who may issue each command is {@link TicketPolicy}'s concern, not this class's.
 */
public final class TicketStateMachine {

    private static final Map<TicketStatus, Map<TicketCommand, TicketStatus>> TRANSITIONS = Map.of(
            TicketStatus.NEW,
            Map.of(TicketCommand.ASSIGN, TicketStatus.ASSIGNED, TicketCommand.CANCEL, TicketStatus.CANCELLED),
            TicketStatus.ASSIGNED,
            Map.of(TicketCommand.START, TicketStatus.IN_PROGRESS, TicketCommand.CANCEL, TicketStatus.CANCELLED),
            TicketStatus.IN_PROGRESS,
            Map.of(TicketCommand.REQUEST_COMPLETION, TicketStatus.COMPLETION_REQUESTED),
            TicketStatus.COMPLETION_REQUESTED,
            Map.of(
                    TicketCommand.APPROVE_COMPLETION, TicketStatus.CLOSED,
                    TicketCommand.REJECT_COMPLETION, TicketStatus.IN_PROGRESS),
            TicketStatus.CLOSED,
            Map.of(),
            TicketStatus.CANCELLED,
            Map.of());

    private TicketStateMachine() {}

    /** The status after the command, or {@link IllegalTransitionException}. */
    public static TicketStatus next(TicketStatus from, TicketCommand command) {
        return target(from, command).orElseThrow(() -> new IllegalTransitionException(from, command));
    }

    public static Optional<TicketStatus> target(TicketStatus from, TicketCommand command) {
        return Optional.ofNullable(TRANSITIONS.get(from).get(command));
    }
}

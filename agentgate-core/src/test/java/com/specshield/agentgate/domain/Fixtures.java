package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Synthetic tenants, users and tickets for domain tests. */
final class Fixtures {

    static final Instant T0 = Instant.parse("2026-12-01T09:00:00Z");
    static final String CORRELATION = "test-correlation-1";

    static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    static final UUID REQUESTER_A = UUID.fromString("00000000-0000-0000-0001-00000000000a");
    static final UUID OTHER_REQUESTER_A = UUID.fromString("00000000-0000-0000-0004-00000000000a");
    static final UUID STAFF_A = UUID.fromString("00000000-0000-0000-0002-00000000000a");
    static final UUID SUPERVISOR_A = UUID.fromString("00000000-0000-0000-0003-00000000000a");
    static final UUID STAFF_B = UUID.fromString("00000000-0000-0000-0002-00000000000b");
    static final UUID SUPERVISOR_B = UUID.fromString("00000000-0000-0000-0003-00000000000b");

    static final Actor requesterA = Actor.human(TENANT_A, REQUESTER_A, Role.REQUESTER);
    static final Actor otherRequesterA = Actor.human(TENANT_A, OTHER_REQUESTER_A, Role.REQUESTER);
    static final Actor staffA = Actor.human(TENANT_A, STAFF_A, Role.STAFF);
    static final Actor supervisorA = Actor.human(TENANT_A, SUPERVISOR_A, Role.SUPERVISOR);
    static final Actor staffB = Actor.human(TENANT_B, STAFF_B, Role.STAFF);
    static final Actor supervisorB = Actor.human(TENANT_B, SUPERVISOR_B, Role.SUPERVISOR);
    static final Actor agentStaffA =
            Actor.agent(TENANT_A, STAFF_A, Role.STAFF, "claude-playground", Set.of("tickets:read", "tickets:write"));

    static final Technician technicianA =
            new Technician(UUID.randomUUID(), TENANT_A, "Synthetic Tech One", Set.of("hvac"), "north");
    static final Technician technicianB =
            new Technician(UUID.randomUUID(), TENANT_B, "Synthetic Tech Two", Set.of("plumbing"), "south");

    static final NewTicket INPUT =
            new NewTicket("Leaking valve in plant room", "Synthetic description.", Priority.HIGH, "1 Example Way");

    private Fixtures() {}

    static Ticket newTicket(Actor creator) {
        return TicketWorkflow.create(UUID.randomUUID(), new TicketNumber(1042), INPUT, creator, T0, CORRELATION)
                .ticket();
    }

    /** A ticket of tenant A, moved to the given status by humans. */
    static Ticket ticketIn(TicketStatus status) {
        Ticket ticket = newTicket(requesterA);
        return switch (status) {
            case NEW -> ticket;
            case ASSIGNED -> assigned(ticket);
            case IN_PROGRESS -> started(assigned(ticket));
            case COMPLETION_REQUESTED -> requested(started(assigned(ticket))).ticket();
            case CLOSED -> {
                TicketChange requested = requested(started(assigned(ticket)));
                yield TicketWorkflow.approveCompletion(
                                requested.ticket(), requested.approval().orElseThrow(), supervisorA, T0, CORRELATION)
                        .ticket();
            }
            case CANCELLED ->
                TicketWorkflow.cancel(ticket, "duplicate", requesterA, T0, CORRELATION)
                        .ticket();
        };
    }

    static Ticket assigned(Ticket ticket) {
        return TicketWorkflow.assign(ticket, technicianA, staffA, T0, CORRELATION)
                .ticket();
    }

    static Ticket started(Ticket ticket) {
        return TicketWorkflow.start(ticket, staffA, T0, CORRELATION).ticket();
    }

    static TicketChange requested(Ticket ticket) {
        return TicketWorkflow.requestCompletion(ticket, UUID.randomUUID(), "done", staffA, T0, CORRELATION);
    }
}

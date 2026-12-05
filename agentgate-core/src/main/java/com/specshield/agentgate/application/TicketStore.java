package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketNumber;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Tickets, always within one tenant. Implemented by persistence. */
public interface TicketStore {

    Optional<Ticket> find(UUID tenantId, UUID ticketId);

    Optional<Ticket> findByNumber(UUID tenantId, TicketNumber number);

    /** Every ticket of the tenant, by number. Search with filters and paging arrives with the REST API (B2). */
    List<Ticket> list(UUID tenantId);

    /** The next free number of the tenant, atomically (FS-1001, FS-1002, ...). */
    TicketNumber nextNumber(UUID tenantId);

    /**
     * Inserts a new ticket or updates a stored one. An update fails with
     * {@link org.springframework.orm.ObjectOptimisticLockingFailureException} when the stored version differs from
     * {@link Ticket#version()}.
     *
     * @return the ticket as stored, with its new version
     */
    Ticket save(Ticket ticket);
}

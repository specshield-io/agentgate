package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.TicketStore;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketNumber;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

@Component
class JpaTicketStore implements TicketStore {

    /** First number handed out to a tenant: FS-1001. */
    static final long FIRST_NUMBER = 1001;

    private final TicketRepository tickets;
    private final JdbcClient jdbc;

    JpaTicketStore(TicketRepository tickets, JdbcClient jdbc) {
        this.tickets = tickets;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Ticket> find(UUID tenantId, UUID ticketId) {
        return tickets.findByTenantIdAndId(tenantId, ticketId).map(TicketEntity::toDomain);
    }

    @Override
    public Optional<Ticket> findByNumber(UUID tenantId, TicketNumber number) {
        return tickets.findByTenantIdAndNumber(tenantId, number.value()).map(TicketEntity::toDomain);
    }

    @Override
    public List<Ticket> list(UUID tenantId) {
        return tickets.findByTenantIdOrderByNumberAsc(tenantId).stream()
                .map(TicketEntity::toDomain)
                .toList();
    }

    /** One statement, so concurrent callers never get the same number. */
    @Override
    public TicketNumber nextNumber(UUID tenantId) {
        long value = jdbc.sql("""
                        INSERT INTO ticket_counters (tenant_id, next_value) VALUES (:tenantId, :first + 1)
                        ON CONFLICT (tenant_id) DO UPDATE SET next_value = ticket_counters.next_value + 1
                        RETURNING next_value - 1""")
                .param("tenantId", tenantId)
                .param("first", FIRST_NUMBER)
                .query(Long.class)
                .single();
        return new TicketNumber(value);
    }

    @Override
    public Ticket save(Ticket ticket) {
        Optional<TicketEntity> stored = tickets.findByTenantIdAndId(ticket.tenantId(), ticket.id());
        TicketEntity entity;
        if (stored.isPresent()) {
            entity = stored.get();
            if (entity.version() != ticket.version()) {
                throw new ObjectOptimisticLockingFailureException(TicketEntity.class, ticket.id());
            }
            entity.update(ticket);
        } else {
            entity = tickets.save(new TicketEntity(ticket));
        }
        tickets.flush();
        return entity.toDomain();
    }
}

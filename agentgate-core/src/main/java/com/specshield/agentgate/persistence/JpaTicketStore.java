package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.PageQuery;
import com.specshield.agentgate.application.PageResult;
import com.specshield.agentgate.application.TicketFilter;
import com.specshield.agentgate.application.TicketStore;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketNumber;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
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

    @Override
    public PageResult<Ticket> search(UUID tenantId, TicketFilter filter, UUID requesterId, PageQuery page) {
        SqlFilter where = where(tenantId, filter, requesterId);
        long total = jdbc.sql("SELECT count(*) FROM tickets" + where.where())
                .params(where.params())
                .query(Long.class)
                .single();
        List<Ticket> items = total == 0 ? List.of() : load(tenantId, where, page.size(), page.offset());
        return new PageResult<>(items, page.page(), page.size(), total);
    }

    @Override
    public List<Ticket> export(UUID tenantId, TicketFilter filter, int limit) {
        return load(tenantId, where(tenantId, filter, null), limit, 0);
    }

    private static SqlFilter where(UUID tenantId, TicketFilter filter, UUID requesterId) {
        return new SqlFilter(tenantId)
                .and(
                        "status = :status",
                        "status",
                        filter.status() == null ? null : filter.status().name())
                .and(
                        "priority = :priority",
                        "priority",
                        filter.priority() == null ? null : filter.priority().name())
                .and("requester_id = :requesterId", "requesterId", requesterId)
                .and("search_vector @@ websearch_to_tsquery('english', :q)", "q", filter.text());
    }

    /** Ids by SQL (filters, full text, order, page), then the entities by id within the tenant, in that order. */
    private List<Ticket> load(UUID tenantId, SqlFilter where, int limit, long offset) {
        List<UUID> ids = jdbc.sql(
                        "SELECT id FROM tickets" + where.where() + " ORDER BY number DESC LIMIT :limit OFFSET :offset")
                .params(where.params())
                .param("limit", limit)
                .param("offset", offset)
                .query(UUID.class)
                .list();
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Ticket> byId = tickets.findByTenantIdAndIdIn(tenantId, ids).stream()
                .collect(Collectors.toMap(TicketEntity::id, TicketEntity::toDomain));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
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

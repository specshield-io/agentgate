package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.AuditLog;
import com.specshield.agentgate.application.PageQuery;
import com.specshield.agentgate.application.PageResult;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditEvent;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class JpaAuditLog implements AuditLog {

    private final AuditEventRepository events;
    private final JdbcClient jdbc;

    JpaAuditLog(AuditEventRepository events, JdbcClient jdbc) {
        this.events = events;
        this.jdbc = jdbc;
    }

    @Override
    public PageResult<AuditEvent> search(UUID tenantId, UUID ticketId, ActorType actorType, PageQuery page) {
        SqlFilter where = filter(tenantId, ticketId, actorType);
        long total = jdbc.sql("SELECT count(*) FROM audit_events" + where.where())
                .params(where.params())
                .query(Long.class)
                .single();
        List<AuditEvent> items = total == 0 ? List.of() : newest(tenantId, where, page.size(), page.offset());
        return new PageResult<>(items, page.page(), page.size(), total);
    }

    @Override
    public List<AuditEvent> export(UUID tenantId, UUID ticketId, ActorType actorType, int limit) {
        return newest(tenantId, filter(tenantId, ticketId, actorType), limit, 0);
    }

    private static SqlFilter filter(UUID tenantId, UUID ticketId, ActorType actorType) {
        return new SqlFilter(tenantId)
                .and("ticket_id = :ticketId", "ticketId", ticketId)
                .and("actor_type = :actorType", "actorType", actorType == null ? null : actorType.name());
    }

    private List<AuditEvent> newest(UUID tenantId, SqlFilter where, int limit, long offset) {
        List<Long> ids = jdbc.sql(
                        "SELECT id FROM audit_events" + where.where() + " ORDER BY id DESC LIMIT :limit OFFSET :offset")
                .params(where.params())
                .param("limit", limit)
                .param("offset", offset)
                .query(Long.class)
                .list();
        Map<Long, AuditEvent> byId = ids.isEmpty()
                ? Map.of()
                : events.findByTenantIdAndIdIn(tenantId, ids).stream()
                        .collect(Collectors.toMap(AuditEventEntity::id, AuditEventEntity::toDomain));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    @Override
    public void append(AuditEvent event) {
        events.save(new AuditEventEntity(event));
    }

    @Override
    public List<AuditEvent> forTicket(UUID tenantId, UUID ticketId) {
        return events.findByTenantIdAndTicketIdOrderByIdAsc(tenantId, ticketId).stream()
                .map(AuditEventEntity::toDomain)
                .toList();
    }

    @Override
    public List<AuditEvent> list(UUID tenantId) {
        return events.findByTenantIdOrderByIdAsc(tenantId).stream()
                .map(AuditEventEntity::toDomain)
                .toList();
    }
}

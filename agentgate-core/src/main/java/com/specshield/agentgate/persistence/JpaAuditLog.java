package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.AuditLog;
import com.specshield.agentgate.domain.AuditEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class JpaAuditLog implements AuditLog {

    private final AuditEventRepository events;

    JpaAuditLog(AuditEventRepository events) {
        this.events = events;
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

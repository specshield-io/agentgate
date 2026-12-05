package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.AuditEvent;
import java.util.List;
import java.util.UUID;

/** The append-only audit trail, within one tenant. Implemented by persistence; there is no update or delete. */
public interface AuditLog {

    void append(AuditEvent event);

    List<AuditEvent> forTicket(UUID tenantId, UUID ticketId);

    List<AuditEvent> list(UUID tenantId);
}

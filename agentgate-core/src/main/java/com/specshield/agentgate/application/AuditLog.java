package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditEvent;
import java.util.List;
import java.util.UUID;

/** The append-only audit trail, within one tenant. Implemented by persistence; there is no update or delete. */
public interface AuditLog {

    void append(AuditEvent event);

    List<AuditEvent> forTicket(UUID tenantId, UUID ticketId);

    List<AuditEvent> list(UUID tenantId);

    /** One page of the tenant's audit trail, newest first, optionally for one ticket and/or one actor type. */
    PageResult<AuditEvent> search(UUID tenantId, UUID ticketId, ActorType actorType, PageQuery page);

    /** The newest {@code limit} events of the tenant, newest first, with the same optional filters as search. */
    List<AuditEvent> export(UUID tenantId, UUID ticketId, ActorType actorType, int limit);
}

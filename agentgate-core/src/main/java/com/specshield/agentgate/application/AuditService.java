package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditEvent;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.TicketPolicy;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reading the audit trail of the caller's tenant (supervisors). There is no way to change it. */
@Service
public class AuditService {

    private final AuditLog audit;

    public AuditService(AuditLog audit) {
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<AuditEvent> search(Actor actor, UUID ticketId, ActorType actorType, PageQuery page) {
        if (!TicketPolicy.canReadAudit(actor)) {
            throw new NotPermittedException("read audit trail");
        }
        return audit.search(actor.tenantId(), ticketId, actorType, page);
    }
}

package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.TicketPolicy;
import org.springframework.stereotype.Service;

/**
 * Reading the tenant's log of AI agent tool calls ({@code agent_audit}), for supervisors. Arguments appear only as a
 * hash and a redacted copy, as they were recorded. There is no way to change the log.
 */
@Service
public class AgentActivityService {

    private final AgentAuditLog log;

    public AgentActivityService(AgentAuditLog log) {
        this.log = log;
    }

    public PageResult<AgentCall> search(Actor actor, String clientId, PageQuery page) {
        if (!TicketPolicy.canReadAudit(actor)) {
            throw new NotPermittedException("read agent activity");
        }
        return log.search(actor.tenantId(), clientId == null || clientId.isBlank() ? null : clientId, page);
    }
}

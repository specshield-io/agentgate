package com.specshield.agentgate.application;

import java.util.UUID;

/** Port: the append-only log of agent tool calls ({@code agent_audit}). Each record commits on its own. */
public interface AgentAuditLog {

    void record(AgentCall call);

    /** One page of the tenant's agent tool calls, newest first, optionally for one client. */
    PageResult<AgentCall> search(UUID tenantId, String clientId, PageQuery page);
}

package com.specshield.agentgate.application;

/** Port: the append-only log of agent tool calls ({@code agent_audit}). Each record commits on its own. */
public interface AgentAuditLog {

    void record(AgentCall call);
}

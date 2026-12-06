package com.specshield.agentgate.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Whether AI agents may act for a tenant.
 *
 * @param updatedAt when a supervisor last changed it (null: never changed, the default)
 * @param updatedBy who changed it (null: never changed)
 */
public record AgentAccess(boolean enabled, Instant updatedAt, UUID updatedBy) {

    static final AgentAccess DEFAULT = new AgentAccess(true, null, null);
}

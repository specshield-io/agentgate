package com.specshield.agentgate.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port: per-tenant feature flags (the agent kill switch). */
public interface FeatureFlags {

    /** The tenant's agent access setting, if one was ever saved (absent: the default, enabled). */
    Optional<AgentAccess> agentAccess(UUID tenantId);

    void saveAgentAccess(UUID tenantId, boolean enabled, UUID userId, Instant at);
}

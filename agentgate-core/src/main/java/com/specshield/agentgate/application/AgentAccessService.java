package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.TicketPolicy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The agent kill switch. Every MCP tool call asks {@link #enabled(UUID)}; the answer is cached for at most
 * {@link #MAX_AGE} per tenant, so switching access off takes effect on every instance within a second (and at once on
 * the instance that made the change). Only a HUMAN SUPERVISOR changes it; agent-facing code must never call
 * {@link #change}.
 */
@Service
public class AgentAccessService {

    public static final Duration MAX_AGE = Duration.ofSeconds(1);

    private static final Logger log = LoggerFactory.getLogger(AgentAccessService.class);

    private final FeatureFlags flags;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public AgentAccessService(FeatureFlags flags, Clock clock) {
        this.flags = flags;
        this.clock = clock;
    }

    /** Whether agents may act for the tenant now (cached for at most one second). */
    public boolean enabled(UUID tenantId) {
        Instant now = clock.instant();
        Cached cached = cache.get(tenantId);
        if (cached != null && now.isBefore(cached.fetchedAt().plus(MAX_AGE))) {
            return cached.enabled();
        }
        boolean enabled =
                flags.agentAccess(tenantId).orElse(AgentAccess.DEFAULT).enabled();
        cache.put(tenantId, new Cached(enabled, now));
        return enabled;
    }

    @Transactional(readOnly = true)
    public AgentAccess get(Actor actor) {
        if (!TicketPolicy.canReadAgentAccess(actor)) {
            throw new NotPermittedException("read agent access");
        }
        return flags.agentAccess(actor.tenantId()).orElse(AgentAccess.DEFAULT);
    }

    @Transactional
    public AgentAccess change(Actor actor, boolean enabled) {
        if (!TicketPolicy.canChangeAgentAccess(actor)) {
            throw new NotPermittedException("change agent access");
        }
        Instant now = clock.instant();
        flags.saveAgentAccess(actor.tenantId(), enabled, actor.userId(), now);
        cache.remove(actor.tenantId());
        log.warn(
                "Agent access {} for tenant {} by supervisor {}",
                enabled ? "enabled" : "DISABLED",
                actor.tenantId(),
                actor.userId());
        return new AgentAccess(enabled, now, actor.userId());
    }

    private record Cached(boolean enabled, Instant fetchedAt) {}
}

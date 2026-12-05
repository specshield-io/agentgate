package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The caller of a command, as established from its credentials (B3 maps a JWT to an Actor).
 *
 * <p>Every actor acts as a user of one tenant and has that user's role. An agent never has more rights than the user
 * it acts for, and some actions are refused to agents whatever their role or scopes (see {@link TicketPolicy}).
 * Scopes are recorded for the transport layers (REST, MCP), which check them per operation; domain policies do not
 * grant anything because of a scope.
 */
public record Actor(ActorType type, UUID tenantId, UUID userId, Role role, String clientId, Set<String> scopes) {

    public Actor {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(role, "role");
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        if (type == ActorType.AGENT && (clientId == null || clientId.isBlank())) {
            throw new IllegalArgumentException("an agent must have a clientId");
        }
    }

    public static Actor human(UUID tenantId, UUID userId, Role role) {
        return new Actor(ActorType.HUMAN, tenantId, userId, role, null, Set.of());
    }

    public static Actor agent(UUID tenantId, UUID userId, Role role, String clientId, Set<String> scopes) {
        return new Actor(ActorType.AGENT, tenantId, userId, role, clientId, scopes);
    }

    public boolean isHuman() {
        return type == ActorType.HUMAN;
    }

    public ActorRef ref() {
        return new ActorRef(type, userId, clientId);
    }
}

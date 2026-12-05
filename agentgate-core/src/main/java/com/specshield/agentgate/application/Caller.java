package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.ActorType;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Who is calling, as established by authentication (the bearer token): tenant, user, OAuth client and whether the
 * client is a first-party human interface (HUMAN) or anything else (AGENT). The role is deliberately absent: it comes
 * from the directory, never from the token.
 */
public record Caller(UUID tenantId, UUID userId, ActorType type, String clientId, Set<String> scopes) {

    public Caller {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(type, "type");
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    /** Stable key of this caller within its tenant: the user and, for agents, the client acting for them. */
    public String key() {
        return userId + "/" + (clientId == null ? "-" : clientId);
    }
}

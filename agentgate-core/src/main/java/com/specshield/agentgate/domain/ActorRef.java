package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Who did something, as recorded on tickets, approvals and audit events.
 *
 * @param type HUMAN or AGENT
 * @param userId the user who acted, or on whose behalf the agent acted
 * @param clientId the OAuth client; always set for agents, may be null for humans
 */
public record ActorRef(ActorType type, UUID userId, String clientId) {

    public ActorRef {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(userId, "userId");
        if (type == ActorType.AGENT && (clientId == null || clientId.isBlank())) {
            throw new IllegalArgumentException("an agent must have a clientId");
        }
    }
}

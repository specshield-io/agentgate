package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ActorRef;
import com.specshield.agentgate.domain.ActorType;
import java.util.UUID;

/** Maps an {@link ActorRef} to and from its three columns (type, user id, client id). */
final class ActorColumns {

    private ActorColumns() {}

    static ActorRef of(ActorType type, UUID userId, String clientId) {
        return type == null ? null : new ActorRef(type, userId, clientId);
    }
}

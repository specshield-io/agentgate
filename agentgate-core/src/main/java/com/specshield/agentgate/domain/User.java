package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.UUID;

/** A person in one tenant with one role. Synthetic demo users only. */
public record User(UUID id, UUID tenantId, String displayName, Role role) {

    public User {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        displayName = Text.required(displayName, "displayName", 1, 120);
        Objects.requireNonNull(role, "role");
    }
}

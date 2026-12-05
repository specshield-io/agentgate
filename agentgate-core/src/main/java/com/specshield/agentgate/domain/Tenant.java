package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.UUID;

/** A customer company. Every other record belongs to exactly one tenant. */
public record Tenant(UUID id, String name) {

    public Tenant {
        Objects.requireNonNull(id, "id");
        name = Text.required(name, "name", 1, 120);
    }
}

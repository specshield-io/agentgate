package com.specshield.agentgate.domain;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** A field technician who can be assigned to tickets of their own tenant. */
public record Technician(UUID id, UUID tenantId, String name, Set<String> skills, String region) {

    public Technician {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        name = Text.required(name, "name", 1, 120);
        skills = Set.copyOf(Objects.requireNonNull(skills, "skills"));
        region = Text.required(region, "region", 1, 60);
    }
}

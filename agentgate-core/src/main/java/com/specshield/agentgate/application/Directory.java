package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Technician;
import com.specshield.agentgate.domain.Tenant;
import com.specshield.agentgate.domain.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Tenants, their users and their technicians. Implemented by persistence. */
public interface Directory {

    boolean hasTenants();

    void save(Tenant tenant);

    void save(User user);

    void save(Technician technician);

    Optional<Tenant> tenant(UUID tenantId);

    Optional<User> user(UUID tenantId, UUID userId);

    List<User> users(UUID tenantId);

    Optional<Technician> technician(UUID tenantId, UUID technicianId);

    List<Technician> technicians(UUID tenantId);
}

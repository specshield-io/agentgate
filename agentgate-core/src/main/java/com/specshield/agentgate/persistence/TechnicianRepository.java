package com.specshield.agentgate.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface TechnicianRepository extends Repository<TechnicianEntity, UUID> {

    Optional<TechnicianEntity> findByTenantIdAndId(UUID tenantId, UUID id);

    List<TechnicianEntity> findByTenantIdOrderByNameAsc(UUID tenantId);

    TechnicianEntity save(TechnicianEntity technician);
}

package com.specshield.agentgate.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface UserRepository extends Repository<UserEntity, UUID> {

    Optional<UserEntity> findByTenantIdAndId(UUID tenantId, UUID id);

    List<UserEntity> findByTenantIdOrderByDisplayNameAsc(UUID tenantId);

    UserEntity save(UserEntity user);
}

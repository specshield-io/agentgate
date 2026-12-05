package com.specshield.agentgate.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Tenant-scoped by construction: these interfaces extend the bare {@link Repository}, so inherited methods such as
 * {@code findById} or {@code findAll} do not exist. Every query takes the tenant id (checked by
 * RepositoryTenantScopeTest).
 */
interface TenantRepository extends Repository<TenantEntity, UUID> {

    Optional<TenantEntity> findByTenantId(UUID tenantId);

    /** The one query without a tenant: used only to decide whether to seed demo data. */
    @Query("select count(t) > 0 from TenantEntity t")
    boolean anyTenantExists();

    TenantEntity save(TenantEntity tenant);
}

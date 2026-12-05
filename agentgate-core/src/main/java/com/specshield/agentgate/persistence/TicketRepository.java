package com.specshield.agentgate.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface TicketRepository extends Repository<TicketEntity, UUID> {

    Optional<TicketEntity> findByTenantIdAndId(UUID tenantId, UUID id);

    Optional<TicketEntity> findByTenantIdAndNumber(UUID tenantId, long number);

    List<TicketEntity> findByTenantIdOrderByNumberAsc(UUID tenantId);

    List<TicketEntity> findByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    TicketEntity save(TicketEntity ticket);

    void flush();
}

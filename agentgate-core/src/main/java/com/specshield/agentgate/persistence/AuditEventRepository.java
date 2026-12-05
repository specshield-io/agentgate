package com.specshield.agentgate.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Insert and read only: there is no update or delete method, and the database refuses both. */
interface AuditEventRepository extends Repository<AuditEventEntity, Long> {

    List<AuditEventEntity> findByTenantIdAndTicketIdOrderByIdAsc(UUID tenantId, UUID ticketId);

    List<AuditEventEntity> findByTenantIdOrderByIdAsc(UUID tenantId);

    List<AuditEventEntity> findByTenantIdAndIdIn(UUID tenantId, Collection<Long> ids);

    AuditEventEntity save(AuditEventEntity event);
}

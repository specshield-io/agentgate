package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ApprovalDecision;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface ApprovalRepository extends Repository<ApprovalEntity, UUID> {

    Optional<ApprovalEntity> findByTenantIdAndId(UUID tenantId, UUID id);

    List<ApprovalEntity> findByTenantIdAndTicketIdOrderByRequestedAtAsc(UUID tenantId, UUID ticketId);

    List<ApprovalEntity> findByTenantIdAndDecisionOrderByRequestedAtAsc(UUID tenantId, ApprovalDecision decision);

    ApprovalEntity save(ApprovalEntity approval);

    void flush();
}

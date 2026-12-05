package com.specshield.agentgate.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface CommentRepository extends Repository<CommentEntity, UUID> {

    List<CommentEntity> findByTenantIdAndTicketIdOrderByCreatedAtAscIdAsc(UUID tenantId, UUID ticketId);

    CommentEntity save(CommentEntity comment);
}

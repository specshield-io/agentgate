package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.ApprovalStore;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

@Component
class JpaApprovalStore implements ApprovalStore {

    private final ApprovalRepository approvals;

    JpaApprovalStore(ApprovalRepository approvals) {
        this.approvals = approvals;
    }

    @Override
    public Optional<Approval> find(UUID tenantId, UUID approvalId) {
        return approvals.findByTenantIdAndId(tenantId, approvalId).map(ApprovalEntity::toDomain);
    }

    @Override
    public List<Approval> listForTicket(UUID tenantId, UUID ticketId) {
        return approvals.findByTenantIdAndTicketIdOrderByRequestedAtAsc(tenantId, ticketId).stream()
                .map(ApprovalEntity::toDomain)
                .toList();
    }

    @Override
    public List<Approval> list(UUID tenantId, ApprovalDecision decision) {
        return approvals.findByTenantIdAndDecisionOrderByRequestedAtAsc(tenantId, decision).stream()
                .map(ApprovalEntity::toDomain)
                .toList();
    }

    @Override
    public Approval save(Approval approval) {
        Optional<ApprovalEntity> stored = approvals.findByTenantIdAndId(approval.tenantId(), approval.id());
        ApprovalEntity entity;
        if (stored.isPresent()) {
            entity = stored.get();
            if (entity.version() != approval.version()) {
                throw new ObjectOptimisticLockingFailureException(ApprovalEntity.class, approval.id());
            }
            entity.update(approval);
        } else {
            entity = approvals.save(new ApprovalEntity(approval));
        }
        approvals.flush();
        return entity.toDomain();
    }
}

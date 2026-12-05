package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Completion approvals, always within one tenant. Implemented by persistence. */
public interface ApprovalStore {

    Optional<Approval> find(UUID tenantId, UUID approvalId);

    List<Approval> listForTicket(UUID tenantId, UUID ticketId);

    List<Approval> list(UUID tenantId, ApprovalDecision decision);

    Approval save(Approval approval);
}

package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ActorRef;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "approvals")
class ApprovalEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "ticket_id")
    private UUID ticketId;

    @Enumerated(EnumType.STRING)
    @Column(name = "requested_by_type")
    private ActorType requestedByType;

    @Column(name = "requested_by_user_id")
    private UUID requestedByUserId;

    @Column(name = "requested_by_client_id")
    private String requestedByClientId;

    @Column(name = "requested_at")
    private Instant requestedAt;

    private String note;

    @Enumerated(EnumType.STRING)
    private ApprovalDecision decision;

    @Enumerated(EnumType.STRING)
    @Column(name = "decided_by_type")
    private ActorType decidedByType;

    @Column(name = "decided_by_user_id")
    private UUID decidedByUserId;

    @Column(name = "decided_by_client_id")
    private String decidedByClientId;

    @Column(name = "decided_at")
    private Instant decidedAt;

    private String reason;

    @Version
    private Long version;

    protected ApprovalEntity() {}

    ApprovalEntity(Approval approval) {
        this.id = approval.id();
        this.tenantId = approval.tenantId();
        this.ticketId = approval.ticketId();
        this.requestedByType = approval.requestedBy().type();
        this.requestedByUserId = approval.requestedBy().userId();
        this.requestedByClientId = approval.requestedBy().clientId();
        this.requestedAt = approval.requestedAt();
        this.note = approval.note();
        update(approval);
    }

    /** Copies the decision. The request itself never changes. */
    void update(Approval approval) {
        this.decision = approval.decision();
        ActorRef decider = approval.decidedBy();
        this.decidedByType = decider == null ? null : decider.type();
        this.decidedByUserId = decider == null ? null : decider.userId();
        this.decidedByClientId = decider == null ? null : decider.clientId();
        this.decidedAt = approval.decidedAt();
        this.reason = approval.reason();
    }

    long version() {
        return version == null ? 0 : version;
    }

    Approval toDomain() {
        return new Approval(
                id,
                tenantId,
                ticketId,
                ActorColumns.of(requestedByType, requestedByUserId, requestedByClientId),
                requestedAt,
                note,
                decision,
                ActorColumns.of(decidedByType, decidedByUserId, decidedByClientId),
                decidedAt,
                reason,
                version());
    }
}

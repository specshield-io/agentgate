package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketNumber;
import com.specshield.agentgate.domain.TicketStatus;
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
@Table(name = "tickets")
class TicketEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    private long number;
    private String title;
    private String description;

    @Enumerated(EnumType.STRING)
    private Priority priority;

    @Column(name = "site_address")
    private String siteAddress;

    @Column(name = "requester_id")
    private UUID requesterId;

    @Column(name = "assigned_technician_id")
    private UUID assignedTechnicianId;

    @Enumerated(EnumType.STRING)
    private TicketStatus status;

    /** Optimistic locking: Hibernate adds {@code AND version = ?} to every update and increments it. */
    @Version
    private Long version;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "created_by_type")
    private ActorType createdByType;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    @Column(name = "created_by_client_id")
    private String createdByClientId;

    protected TicketEntity() {}

    TicketEntity(Ticket ticket) {
        this.id = ticket.id();
        this.tenantId = ticket.tenantId();
        this.number = ticket.number().value();
        this.title = ticket.title();
        this.description = ticket.description();
        this.priority = ticket.priority();
        this.siteAddress = ticket.siteAddress();
        this.requesterId = ticket.requesterId();
        this.createdAt = ticket.createdAt();
        this.createdByType = ticket.createdBy().type();
        this.createdByUserId = ticket.createdBy().userId();
        this.createdByClientId = ticket.createdBy().clientId();
        update(ticket);
    }

    /** Copies what a workflow command can change. Identity, text and creator never change. */
    void update(Ticket ticket) {
        this.assignedTechnicianId = ticket.assignedTechnicianId();
        this.status = ticket.status();
        this.updatedAt = ticket.updatedAt();
    }

    UUID id() {
        return id;
    }

    long version() {
        return version == null ? 0 : version;
    }

    Ticket toDomain() {
        return new Ticket(
                id,
                tenantId,
                new TicketNumber(number),
                title,
                description,
                priority,
                siteAddress,
                requesterId,
                assignedTechnicianId,
                status,
                version(),
                createdAt,
                updatedAt,
                ActorColumns.of(createdByType, createdByUserId, createdByClientId));
    }
}

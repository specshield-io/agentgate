package com.specshield.agentgate.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A service ticket. Immutable: {@link TicketWorkflow} returns a changed copy together with its audit event.
 *
 * <p>Title, description and site address are written by end users and are <strong>untrusted data</strong>. They are
 * validated for length only, stored verbatim and never interpreted. Audit summaries never contain them.
 *
 * @param version the optimistic-locking version this copy was read at (0 for a ticket not stored yet)
 * @param assignedTechnicianId null until assigned
 */
public record Ticket(
        UUID id,
        UUID tenantId,
        TicketNumber number,
        String title,
        String description,
        Priority priority,
        String siteAddress,
        UUID requesterId,
        UUID assignedTechnicianId,
        TicketStatus status,
        long version,
        Instant createdAt,
        Instant updatedAt,
        ActorRef createdBy) {

    public static final int TITLE_MIN = 5;
    public static final int TITLE_MAX = 120;
    public static final int DESCRIPTION_MAX = 4_000;
    public static final int SITE_ADDRESS_MAX = 200;
    /** Most links (URLs) a description may contain. */
    public static final int DESCRIPTION_MAX_LINKS = 20;

    public Ticket {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(number, "number");
        title = Text.required(title, "title", TITLE_MIN, TITLE_MAX);
        description = Text.maxLinks(
                Text.optional(description, "description", DESCRIPTION_MAX), "description", DESCRIPTION_MAX_LINKS);
        Objects.requireNonNull(priority, "priority");
        siteAddress = Text.required(siteAddress, "siteAddress", 1, SITE_ADDRESS_MAX);
        Objects.requireNonNull(requesterId, "requesterId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        Objects.requireNonNull(createdBy, "createdBy");
        if (version < 0) {
            throw new IllegalArgumentException("version must not be negative");
        }
        if (status != TicketStatus.NEW && status != TicketStatus.CANCELLED && assignedTechnicianId == null) {
            throw new IllegalArgumentException("a " + status + " ticket must have a technician");
        }
    }

    Ticket withStatus(TicketStatus newStatus, Instant at) {
        return new Ticket(
                id,
                tenantId,
                number,
                title,
                description,
                priority,
                siteAddress,
                requesterId,
                assignedTechnicianId,
                newStatus,
                version,
                createdAt,
                at,
                createdBy);
    }

    Ticket withTechnician(UUID technicianId, TicketStatus newStatus, Instant at) {
        return new Ticket(
                id,
                tenantId,
                number,
                title,
                description,
                priority,
                siteAddress,
                requesterId,
                technicianId,
                newStatus,
                version,
                createdAt,
                at,
                createdBy);
    }

    /** Status and assignment only: safe to log and audit (no user-written text). */
    String summary() {
        return "status=" + status + (assignedTechnicianId == null ? "" : ", technician=" + assignedTechnicianId);
    }
}

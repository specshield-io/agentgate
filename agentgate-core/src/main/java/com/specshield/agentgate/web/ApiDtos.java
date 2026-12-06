package com.specshield.agentgate.web;

import com.specshield.agentgate.application.PageResult;
import com.specshield.agentgate.application.StatusChange;
import com.specshield.agentgate.domain.ActorRef;
import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Approval;
import com.specshield.agentgate.domain.ApprovalDecision;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.AuditEvent;
import com.specshield.agentgate.domain.Comment;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.Ticket;
import com.specshield.agentgate.domain.TicketStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the ticket API. Limits mirror the domain, which checks them again. */
final class ApiDtos {

    private ApiDtos() {}

    @Schema(description = "Who did something: a person (HUMAN) or an AI agent (AGENT) acting for a user.")
    record ActorResponse(
            ActorType type,
            UUID userId,
            @Schema(nullable = true) String clientId) {
        static ActorResponse of(ActorRef ref) {
            return ref == null ? null : new ActorResponse(ref.type(), ref.userId(), ref.clientId());
        }
    }

    record CreateTicketRequest(
            @NotBlank @Size(min = 5, max = 120) String title,
            @Size(max = 4000) String description,
            @NotNull Priority priority,
            @NotBlank @Size(max = 200) String siteAddress) {}

    @Schema(
            description =
                    "`version`: optional; when given and the ticket has changed since, the command fails with 409.")
    record AssignRequest(
            @NotNull UUID technicianId, @PositiveOrZero Long version) {}

    record VersionRequest(@PositiveOrZero Long version) {}

    record RequestCompletionRequest(
            @Size(max = 1000) String note, @PositiveOrZero Long version) {}

    record CancelRequest(
            @Size(max = 1000) String reason, @PositiveOrZero Long version) {}

    record RejectRequest(@NotBlank @Size(max = 1000) String reason) {}

    record CommentRequest(@NotBlank @Size(max = 4000) String body) {}

    record TicketResponse(
            UUID id,
            @Schema(example = "FS-1042") String number,
            String title,
            String description,
            Priority priority,
            TicketStatus status,
            String siteAddress,
            UUID requesterId,
            @Schema(nullable = true) UUID assignedTechnicianId,
            long version,
            Instant createdAt,
            Instant updatedAt,
            ActorResponse createdBy) {
        static TicketResponse of(Ticket t) {
            return new TicketResponse(
                    t.id(),
                    t.number().toString(),
                    t.title(),
                    t.description(),
                    t.priority(),
                    t.status(),
                    t.siteAddress(),
                    t.requesterId(),
                    t.assignedTechnicianId(),
                    t.version(),
                    t.createdAt(),
                    t.updatedAt(),
                    ActorResponse.of(t.createdBy()));
        }
    }

    record TicketPageResponse(List<TicketResponse> items, int page, int size, long totalItems, long totalPages) {
        static TicketPageResponse of(PageResult<Ticket> page) {
            return new TicketPageResponse(
                    page.items().stream().map(TicketResponse::of).toList(),
                    page.page(),
                    page.size(),
                    page.totalItems(),
                    page.totalPages());
        }
    }

    record CommentResponse(UUID id, UUID ticketId, ActorResponse author, String body, Instant createdAt) {
        static CommentResponse of(Comment c) {
            return new CommentResponse(c.id(), c.ticketId(), ActorResponse.of(c.author()), c.body(), c.createdAt());
        }
    }

    record ApprovalResponse(
            UUID id,
            UUID ticketId,
            ActorResponse requestedBy,
            Instant requestedAt,
            String note,
            ApprovalDecision decision,
            @Schema(nullable = true) ActorResponse decidedBy,
            @Schema(nullable = true) Instant decidedAt,
            String reason) {
        static ApprovalResponse of(Approval a) {
            return new ApprovalResponse(
                    a.id(),
                    a.ticketId(),
                    ActorResponse.of(a.requestedBy()),
                    a.requestedAt(),
                    a.note(),
                    a.decision(),
                    ActorResponse.of(a.decidedBy()),
                    a.decidedAt(),
                    a.reason());
        }
    }

    @Schema(
            description =
                    "One audit event. `before` and `after` summarise status and assignment only, never ticket text.")
    record AuditEventResponse(
            ActorResponse actor,
            AuditAction action,
            UUID ticketId,
            String before,
            String after,
            String correlationId,
            Instant at) {
        static AuditEventResponse of(AuditEvent e) {
            return new AuditEventResponse(
                    ActorResponse.of(e.actor()),
                    e.action(),
                    e.ticketId(),
                    e.before(),
                    e.after(),
                    e.correlationId(),
                    e.at());
        }
    }

    record AuditPageResponse(List<AuditEventResponse> items, int page, int size, long totalItems, long totalPages) {
        static AuditPageResponse of(PageResult<AuditEvent> page) {
            return new AuditPageResponse(
                    page.items().stream().map(AuditEventResponse::of).toList(),
                    page.page(),
                    page.size(),
                    page.totalItems(),
                    page.totalPages());
        }
    }

    @Schema(description = "One step of a ticket's status history: when, what, the status after it, person or agent.")
    record StatusChangeResponse(Instant at, AuditAction action, TicketStatus status, ActorType actorType) {
        static StatusChangeResponse of(StatusChange c) {
            return new StatusChangeResponse(c.at(), c.action(), c.status(), c.actorType());
        }
    }
}

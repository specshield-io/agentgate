package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.AuditEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Insert-only: {@link Immutable} keeps Hibernate from ever issuing an UPDATE, and a database trigger refuses one. */
@Entity
@Immutable
@Table(name = "audit_events")
class AuditEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type")
    private ActorType actorType;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "actor_client_id")
    private String actorClientId;

    @Enumerated(EnumType.STRING)
    private AuditAction action;

    @Column(name = "ticket_id")
    private UUID ticketId;

    @Column(name = "before_summary")
    private String beforeSummary;

    @Column(name = "after_summary")
    private String afterSummary;

    @Column(name = "correlation_id")
    private String correlationId;

    private Instant at;

    protected AuditEventEntity() {}

    AuditEventEntity(AuditEvent event) {
        this.tenantId = event.tenantId();
        this.actorType = event.actor().type();
        this.actorUserId = event.actor().userId();
        this.actorClientId = event.actor().clientId();
        this.action = event.action();
        this.ticketId = event.ticketId();
        this.beforeSummary = event.before();
        this.afterSummary = event.after();
        this.correlationId = event.correlationId();
        this.at = event.at();
    }

    Long id() {
        return id;
    }

    AuditEvent toDomain() {
        return new AuditEvent(
                tenantId,
                ActorColumns.of(actorType, actorUserId, actorClientId),
                action,
                ticketId,
                beforeSummary,
                afterSummary,
                correlationId,
                at);
    }
}

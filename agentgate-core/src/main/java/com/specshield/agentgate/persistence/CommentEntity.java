package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.Comment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Comments are never edited. */
@Entity
@Immutable
@Table(name = "comments")
class CommentEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "ticket_id")
    private UUID ticketId;

    @Enumerated(EnumType.STRING)
    @Column(name = "author_type")
    private ActorType authorType;

    @Column(name = "author_user_id")
    private UUID authorUserId;

    @Column(name = "author_client_id")
    private String authorClientId;

    private String body;

    @Column(name = "created_at")
    private Instant createdAt;

    protected CommentEntity() {}

    CommentEntity(Comment comment) {
        this.id = comment.id();
        this.tenantId = comment.tenantId();
        this.ticketId = comment.ticketId();
        this.authorType = comment.author().type();
        this.authorUserId = comment.author().userId();
        this.authorClientId = comment.author().clientId();
        this.body = comment.body();
        this.createdAt = comment.createdAt();
    }

    Comment toDomain() {
        return new Comment(
                id, tenantId, ticketId, ActorColumns.of(authorType, authorUserId, authorClientId), body, createdAt);
    }
}

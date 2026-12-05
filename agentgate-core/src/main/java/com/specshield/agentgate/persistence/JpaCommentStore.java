package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.CommentStore;
import com.specshield.agentgate.domain.Comment;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class JpaCommentStore implements CommentStore {

    private final CommentRepository comments;

    JpaCommentStore(CommentRepository comments) {
        this.comments = comments;
    }

    @Override
    public Comment save(Comment comment) {
        return comments.save(new CommentEntity(comment)).toDomain();
    }

    @Override
    public List<Comment> listForTicket(UUID tenantId, UUID ticketId) {
        return comments.findByTenantIdAndTicketIdOrderByCreatedAtAscIdAsc(tenantId, ticketId).stream()
                .map(CommentEntity::toDomain)
                .toList();
    }
}

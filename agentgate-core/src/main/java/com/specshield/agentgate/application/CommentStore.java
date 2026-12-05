package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Comment;
import java.util.List;
import java.util.UUID;

/** Ticket comments, always within one tenant. Implemented by persistence. */
public interface CommentStore {

    Comment save(Comment comment);

    List<Comment> listForTicket(UUID tenantId, UUID ticketId);
}

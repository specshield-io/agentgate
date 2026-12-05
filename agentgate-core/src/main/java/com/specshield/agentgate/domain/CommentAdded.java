package com.specshield.agentgate.domain;

/** The result of adding a comment: the comment and its audit event, stored together. */
public record CommentAdded(Comment comment, AuditEvent audit) {}

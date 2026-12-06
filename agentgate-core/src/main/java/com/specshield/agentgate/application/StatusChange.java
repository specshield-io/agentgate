package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.ActorType;
import com.specshield.agentgate.domain.AuditAction;
import com.specshield.agentgate.domain.TicketStatus;
import java.time.Instant;

/**
 * One step of a ticket's status history, derived from its audit events. Carries no user ids and no user-written text,
 * so anyone who may see the ticket may see its history.
 *
 * @param status the status after the step
 * @param actorType who took the step: a person or an AI agent
 */
public record StatusChange(Instant at, AuditAction action, TicketStatus status, ActorType actorType) {}

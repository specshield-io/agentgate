package com.specshield.agentgate.domain;

/** What a caller supplies to create a ticket. Validated when the {@link Ticket} is built. */
public record NewTicket(String title, String description, Priority priority, String siteAddress) {}

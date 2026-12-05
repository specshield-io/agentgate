package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.InvalidInputException;
import com.specshield.agentgate.domain.Priority;
import com.specshield.agentgate.domain.TicketStatus;

/**
 * Ticket search criteria; every part is optional. {@code text} is a PostgreSQL web-search query over title and
 * description (words, "quoted phrases", -excluded), so any input is valid syntax.
 */
public record TicketFilter(TicketStatus status, Priority priority, String text) {

    public static final int TEXT_MAX = 200;

    public TicketFilter {
        text = text == null || text.isBlank() ? null : text.strip();
        if (text != null && text.length() > TEXT_MAX) {
            throw new InvalidInputException("q must be at most " + TEXT_MAX + " characters");
        }
    }

    public static TicketFilter none() {
        return new TicketFilter(null, null, null);
    }
}

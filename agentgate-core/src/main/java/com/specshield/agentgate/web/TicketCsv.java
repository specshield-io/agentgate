package com.specshield.agentgate.web;

import com.specshield.agentgate.domain.Ticket;
import java.util.List;
import java.util.Objects;

/** Columns of the ticket CSV export. */
final class TicketCsv {

    static final List<String> HEADER = List.of(
            "number",
            "status",
            "priority",
            "title",
            "description",
            "site_address",
            "requester_id",
            "assigned_technician_id",
            "created_by_type",
            "created_at",
            "updated_at");

    private TicketCsv() {}

    static List<String> cells(Ticket t) {
        return List.of(
                t.number().toString(),
                t.status().name(),
                t.priority().name(),
                t.title(),
                t.description(),
                t.siteAddress(),
                t.requesterId().toString(),
                Objects.toString(t.assignedTechnicianId(), ""),
                t.createdBy().type().name(),
                t.createdAt().toString(),
                t.updatedAt().toString());
    }
}

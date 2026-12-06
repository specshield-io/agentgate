package com.specshield.agentgate.mcp;

import com.specshield.agentgate.application.StatusChange;
import com.specshield.agentgate.domain.AssignmentCheck;
import com.specshield.agentgate.domain.Comment;
import com.specshield.agentgate.domain.Technician;
import com.specshield.agentgate.domain.Ticket;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/** Domain objects as tool structuredContent: snake_case maps matching {@link ToolSchemas}. No user ids. */
final class Views {

    private Views() {}

    static Map<String, Object> summary(Ticket t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket_number", t.number().toString());
        m.put("title", t.title());
        m.put("status", t.status().name());
        m.put("priority", t.priority().name());
        m.put("assigned_technician_id", id(t.assignedTechnicianId()));
        m.put("updated_at", t.updatedAt().toString());
        return m;
    }

    static Map<String, Object> ticket(
            Ticket t, List<Comment> comments, List<StatusChange> history, List<Technician> technicians) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket_number", t.number().toString());
        m.put("title", t.title());
        m.put("description", t.description());
        m.put("priority", t.priority().name());
        m.put("status", t.status().name());
        m.put("site_address", t.siteAddress());
        m.put("assigned_technician_id", id(t.assignedTechnicianId()));
        m.put("version", t.version());
        m.put("created_at", t.createdAt().toString());
        m.put("updated_at", t.updatedAt().toString());
        m.put("created_by_type", t.createdBy().type().name());
        m.put("comments", comments.stream().map(Views::comment).toList());
        m.put("status_history", history.stream().map(Views::step).toList());
        m.put("technicians", technicians.stream().map(Views::technician).toList());
        return m;
    }

    static Map<String, Object> comment(Comment c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("author_type", c.author().type().name());
        m.put("created_at", c.createdAt().toString());
        m.put("body", c.body());
        return m;
    }

    static Map<String, Object> step(StatusChange s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", s.at().toString());
        m.put("action", s.action().name());
        m.put("status", s.status().name());
        m.put("actor_type", s.actorType().name());
        return m;
    }

    static Map<String, Object> technician(Technician t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("technician_id", t.id().toString());
        m.put("name", t.name());
        m.put("skills", List.copyOf(new TreeSet<>(t.skills())));
        m.put("region", t.region());
        return m;
    }

    static Map<String, Object> warning(AssignmentCheck.Warning w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", w.kind().name());
        m.put("message", w.message());
        return m;
    }

    private static String id(UUID id) {
        return id == null ? null : id.toString();
    }
}

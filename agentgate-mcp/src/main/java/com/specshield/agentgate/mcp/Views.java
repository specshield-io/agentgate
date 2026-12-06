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

/**
 * Domain objects as tool structuredContent: snake_case maps matching {@link ToolSchemas}. No user ids, and no text
 * written by end users: that goes through {@link UntrustedContent}.
 */
final class Views {

    private Views() {}

    static Map<String, Object> summary(Ticket t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket_number", t.number().toString());
        m.put("status", t.status().name());
        m.put("priority", t.priority().name());
        m.put("assigned_technician_id", id(t.assignedTechnicianId()));
        m.put("updated_at", t.updatedAt().toString());
        return m;
    }

    static Map<String, Object> ticket(
            Ticket t,
            List<Comment> comments,
            List<StatusChange> history,
            List<Technician> technicians,
            UntrustedContent untrusted) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket_number", t.number().toString());
        m.put("priority", t.priority().name());
        m.put("status", t.status().name());
        m.put("assigned_technician_id", id(t.assignedTechnicianId()));
        m.put("version", t.version());
        m.put("created_at", t.createdAt().toString());
        m.put("updated_at", t.updatedAt().toString());
        m.put("created_by_type", t.createdBy().type().name());
        List<Map<String, Object>> commentViews = new java.util.ArrayList<>();
        for (int i = 0; i < comments.size(); i++) {
            commentViews.add(comment(i, comments.get(i)));
        }
        m.put("comments", commentViews);
        m.put("status_history", history.stream().map(Views::step).toList());
        m.put("technicians", technicians.stream().map(Views::technician).toList());
        m.put("untrusted_content", untrusted.items());
        return m;
    }

    /** All end-user text of a ticket and its comments, in the envelope. */
    static UntrustedContent untrusted(Ticket t, List<Comment> comments) {
        String number = t.number().toString();
        UntrustedContent content = new UntrustedContent()
                .add(UntrustedContent.Source.TICKET_TITLE, number, null, t.title())
                .add(UntrustedContent.Source.TICKET_DESCRIPTION, number, null, t.description())
                .add(UntrustedContent.Source.TICKET_SITE_ADDRESS, number, null, t.siteAddress());
        for (int i = 0; i < comments.size(); i++) {
            content.add(
                    UntrustedContent.Source.COMMENT, number, i, comments.get(i).body());
        }
        return content;
    }

    static Map<String, Object> comment(int index, Comment c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("comment_index", index);
        m.put("author_type", c.author().type().name());
        m.put("created_at", c.createdAt().toString());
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

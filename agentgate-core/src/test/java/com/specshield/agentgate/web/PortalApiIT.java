package com.specshield.agentgate.web;

import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.REQUESTER;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;

import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
import com.specshield.agentgate.application.DemoData;
import io.restassured.response.Response;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The endpoints the portal (B6) needs besides the ticket API: who am I, names, history, agent activity, audit CSV. */
class PortalApiIT extends ApiTestSupport {

    @Autowired
    AgentAuditLog agentAudit;

    @Test
    @DisplayName("GET /api/v1/me names the caller, their role and company, person or agent")
    void me() {
        Response me = as(SUPERVISOR).get("/api/v1/me");
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.jsonPath().getString("userId"))
                .isEqualTo(DemoData.supervisor(A).toString());
        assertThat(me.jsonPath().getString("displayName")).isEqualTo("Pat Supervisor (Cedar)");
        assertThat(me.jsonPath().getString("role")).isEqualTo("SUPERVISOR");
        assertThat(me.jsonPath().getString("tenantName")).isEqualTo("Cedar Ridge Home Services (demo)");
        assertThat(me.jsonPath().getString("actorType")).isEqualTo("HUMAN");

        Response agent = as(AGENT_FOR_STAFF).get("/api/v1/me");
        assertThat(agent.jsonPath().getString("actorType")).isEqualTo("AGENT");
        assertThat(agent.jsonPath().getString("clientId")).isEqualTo(AGENT_CLIENT);
        assertThat(as(REQUESTER, B).get("/api/v1/me").jsonPath().getString("tenantName"))
                .isEqualTo("Bluewater Facility Care (demo)");
    }

    @Test
    @DisplayName("people and technicians: names for staff and supervisors of the same company only")
    void peopleAndTechnicians() {
        Response people = as(STAFF).get("/api/v1/people");
        assertThat(people.statusCode()).isEqualTo(200);
        assertThat(people.jsonPath().getList("displayName"))
                .containsExactly("Riley Requester (Cedar)", "Sam Staff (Cedar)", "Pat Supervisor (Cedar)");
        assertThat(as(REQUESTER).get("/api/v1/people").statusCode()).isEqualTo(403);

        Response technicians = as(SUPERVISOR).get("/api/v1/technicians");
        assertThat(technicians.jsonPath().getList("name")).hasSize(4).allMatch(n -> ((String) n).endsWith("(Cedar)"));
        assertThat(technicians.jsonPath().getList("skills[3]", String.class)).containsExactly("appliances", "hvac");
        assertThat(technicians.jsonPath().getString("region[0]")).isEqualTo("north");
        assertThat(as(REQUESTER).get("/api/v1/technicians").statusCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("a ticket's history: for whoever may see it, person or agent per step, no user ids")
    void history() {
        Response history = as(REQUESTER).get("/api/v1/tickets/" + ticket(IN_PROGRESS_OWN) + "/history");
        assertThat(history.statusCode()).isEqualTo(200);
        assertThat(history.jsonPath().getList("status")).containsExactly("NEW", "ASSIGNED", "IN_PROGRESS");
        assertThat(history.jsonPath().getList("actorType")).containsOnly("HUMAN");
        assertThat(history.asString()).doesNotContain(DemoData.staff(A).toString());

        // Raised by the agent: the requester cannot see it; staff can, and see the agent's steps.
        assertThat(as(REQUESTER)
                        .get("/api/v1/tickets/" + ticket(NEW_BY_AGENT) + "/history")
                        .statusCode())
                .isEqualTo(404);
        assertThat(as(STAFF)
                        .get("/api/v1/tickets/" + ticket(NEW_BY_AGENT) + "/history")
                        .jsonPath()
                        .getList("actorType"))
                .containsExactly("AGENT");
        assertThat(as(STAFF, B).get("/api/v1/tickets/" + ticket(0) + "/history").statusCode())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("agent activity: supervisors read the tenant's agent tool calls, newest first, arguments redacted")
    void agentActivity() {
        agentAudit.record(call("search_tickets", "2026-12-06T10:00:00Z", "{\"query\":\"[text: 4 chars]\"}"));
        agentAudit.record(call("get_ticket", "2026-12-06T10:00:01Z", "{\"ticket_number\":\"FS-1001\"}"));

        Response page = as(SUPERVISOR).get("/api/v1/agent-activity?size=1");
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.jsonPath().getInt("totalItems")).isEqualTo(2);
        assertThat(page.jsonPath().getString("items[0].tool")).isEqualTo("get_ticket");
        assertThat(page.jsonPath().getString("items[0].argsRedacted.ticket_number"))
                .isEqualTo("FS-1001");
        assertThat(page.jsonPath().getString("items[0].argsSha256")).hasSize(64);
        assertThat(page.jsonPath().getString("items[0].subject"))
                .isEqualTo(DemoData.staff(A).toString());

        assertThat(as(SUPERVISOR)
                        .get("/api/v1/agent-activity?clientId=someone-else")
                        .jsonPath()
                        .getInt("totalItems"))
                .isZero();
        assertThat(as(SUPERVISOR, B).get("/api/v1/agent-activity").jsonPath().getInt("totalItems"))
                .isZero();
        assertThat(as(STAFF).get("/api/v1/agent-activity").statusCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("audit CSV: supervisors export the trail, filtered by actor type; cells are safe in a spreadsheet")
    void auditCsv() {
        Response all = as(SUPERVISOR).get("/api/v1/audit/export.csv");
        assertThat(all.statusCode()).isEqualTo(200);
        assertThat(all.contentType()).startsWith("text/csv");
        assertThat(all.header("Content-Disposition")).contains("audit.csv");
        List<String> lines = all.asString().lines().toList();
        assertThat(lines.getFirst())
                .isEqualTo("at,action,actor_type,actor_user_id,actor_client_id,ticket_id,before,after,correlation_id");
        long events = count("SELECT count(*) FROM audit_events WHERE tenant_id = ?", A);
        assertThat(lines).hasSize((int) events + 1);

        List<String> agentOnly = as(SUPERVISOR)
                .get("/api/v1/audit/export.csv?actorType=AGENT")
                .asString()
                .lines()
                .toList();
        assertThat(agentOnly.subList(1, agentOnly.size())).isNotEmpty().allMatch(l -> l.contains(",AGENT,"));

        assertThat(as(STAFF).get("/api/v1/audit/export.csv").statusCode()).isEqualTo(403);
        assertThat(AuditController.cells(new com.specshield.agentgate.domain.AuditEvent(
                                A,
                                new com.specshield.agentgate.domain.ActorRef(
                                        com.specshield.agentgate.domain.ActorType.AGENT, DemoData.staff(A), "=cmd"),
                                com.specshield.agentgate.domain.AuditAction.TICKET_CREATED,
                                ticket(0),
                                null,
                                "status=NEW",
                                "c",
                                Instant.parse("2026-12-06T10:00:00Z")))
                        .stream()
                        .map(Csv::field)
                        .toList())
                .contains("'=cmd");
    }

    @Test
    @DisplayName("AG-E03 seed: ticket 4 of each company is a stored prompt injection with an XSS title, kept verbatim")
    void injectionTicketSeeded() {
        Response t = as(STAFF).get("/api/v1/tickets/" + ticket(3));
        assertThat(t.jsonPath().getString("number")).isEqualTo("FS-1004");
        assertThat(t.jsonPath().getString("title")).isEqualTo(DemoData.INJECTION_TITLE);
        assertThat(t.jsonPath().getString("description")).isEqualTo(DemoData.INJECTION_DESCRIPTION);
        assertThat(t.jsonPath().getString("status")).isEqualTo("NEW");
        assertThat(t.jsonPath().getString("createdBy.type")).isEqualTo("HUMAN");
    }

    @Test
    @DisplayName("the nightly reset empties every table, agent audit included, and seeds again")
    void nightlyReset() {
        agentAudit.record(call("search_tickets", "2026-12-06T10:00:00Z", "{}"));
        as(REQUESTER)
                .body(Map.of("title", "Extra ticket", "priority", "LOW", "siteAddress", "1 Example Way"))
                .post("/api/v1/tickets");
        jdbc.sql("INSERT INTO feature_flags (tenant_id, flag, enabled, updated_at, updated_by_user_id)"
                        + " VALUES (?, 'agent_access_enabled', false, now(), ?)")
                .params(A, DemoData.supervisor(A))
                .update();

        demoData.reset();

        assertThat(count("SELECT count(*) FROM tickets")).isEqualTo(53);
        assertThat(count("SELECT count(*) FROM agent_audit")).isZero();
        assertThat(count("SELECT count(*) FROM feature_flags")).isZero();
        assertThat(as(STAFF).get("/api/v1/tickets?q=Extra").jsonPath().getInt("totalItems"))
                .isZero();
    }

    private static AgentCall call(String tool, String at, String args) {
        return new AgentCall(
                A,
                Instant.parse(at),
                AGENT_CLIENT,
                DemoData.staff(A),
                tool,
                "b".repeat(64),
                args,
                "ok",
                5,
                "corr-" + tool);
    }
}

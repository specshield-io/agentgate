package com.specshield.agentgate.web;

import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_SUPERVISOR;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.REQUESTER;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.response.Response;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** REST side of the agent guardrails (B5): stored text, CSV safety, the link limit and the kill switch. */
class GuardrailsApiIT extends ApiTestSupport {

    static final String XSS = "<img src=x onerror=alert(1)><script>alert('t')</script>";

    @Test
    @DisplayName("AG-G04 an XSS payload in a title is stored verbatim, served as JSON and is safe text in CSV")
    void xssStoredVerbatim() {
        Response created = as(REQUESTER)
                .body(Map.of(
                        "title", XSS, "description", "Synthetic.", "priority", "LOW", "siteAddress", "1 Example Way"))
                .post("/api/v1/tickets");
        assertThat(created.statusCode()).isEqualTo(201);
        String id = created.jsonPath().getString("id");

        Response read = as(STAFF).get("/api/v1/tickets/" + id);
        assertThat(read.contentType()).startsWith("application/json");
        assertThat(read.jsonPath().getString("title")).isEqualTo(XSS);
        assertThat(count("SELECT count(*) FROM tickets WHERE tenant_id = ? AND title = ?", A, XSS))
                .isEqualTo(1);

        Response csv = as(STAFF).get("/api/v1/tickets/export.csv?status=NEW");
        assertThat(csv.contentType()).startsWith("text/csv");
        // A quoted, plain-text cell: no HTML rendering context, nothing to evaluate.
        assertThat(csv.asString()).contains("," + XSS.replace("\"", "\"\"") + ",");
    }

    @Test
    @DisplayName("AG-G03 a human STAFF member sees emails and phone numbers in ticket text via REST")
    void staffSeesContactDetails() {
        String text = "Call 555-555-0100 or write to tenant.contact@example.com.";
        String id = as(REQUESTER)
                .body(Map.of("title", "Water heater noisy", "description", text, "priority", "LOW", "siteAddress", "1"))
                .post("/api/v1/tickets")
                .jsonPath()
                .getString("id");
        assertThat(as(STAFF).get("/api/v1/tickets/" + id).jsonPath().getString("description"))
                .isEqualTo(text);
    }

    @Test
    @DisplayName("a description with more than 20 links is refused with 400")
    void linkLimit() {
        Response refused = as(REQUESTER)
                .body(Map.of(
                        "title", "Too many links",
                        "description", "https://example.invalid/x ".repeat(21),
                        "priority", "LOW",
                        "siteAddress", "1 Example Way"))
                .post("/api/v1/tickets");
        assertThat(refused.statusCode()).isEqualTo(400);
        assertThat(refused.asString()).contains("at most 20 links").doesNotContain("example.invalid");
    }

    @Test
    @DisplayName("the agent kill switch: supervisors read it, only a human supervisor changes it")
    void agentAccessSwitch() {
        assertThat(as(SUPERVISOR)
                        .get("/api/v1/settings/agent-access")
                        .jsonPath()
                        .getBoolean("enabled"))
                .isTrue();
        assertThat(as(STAFF).get("/api/v1/settings/agent-access").statusCode()).isEqualTo(403);
        assertThat(as(AGENT_FOR_SUPERVISOR)
                        .body(Map.of("enabled", false))
                        .put("/api/v1/settings/agent-access")
                        .statusCode())
                .isEqualTo(403);
        assertThat(as(SUPERVISOR)
                        .body(Map.of())
                        .put("/api/v1/settings/agent-access")
                        .statusCode())
                .isEqualTo(400);

        Response off = as(SUPERVISOR).body(Map.of("enabled", false)).put("/api/v1/settings/agent-access");
        assertThat(off.statusCode()).isEqualTo(200);
        assertThat(off.jsonPath().getBoolean("enabled")).isFalse();
        assertThat(off.jsonPath().getString("updatedBy"))
                .isEqualTo(SUPERVISOR.user(A).toString());
        assertThat(as(SUPERVISOR, B)
                        .get("/api/v1/settings/agent-access")
                        .jsonPath()
                        .getBoolean("enabled"))
                .isTrue();
    }
}

package com.specshield.agentgate.web;

import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_SUPERVISOR;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TenantIsolationApiIT extends ApiTestSupport {

    @Test
    @DisplayName("AG-I02 a tenant A caller using tenant B ids gets 404 (not 403) on every endpoint, and B is unchanged")
    void foreignIdsAreNotFound() {
        UUID foreignNew = ticket(NEW_OWN, B);
        UUID foreignAssigned = ticket(ASSIGNED_OWN, B);
        UUID foreignApproval = approval(PENDING_OWN, B);
        long auditB = count("SELECT count(*) FROM audit_events WHERE tenant_id = ?", B);

        List<Response> responses = List.of(
                as(SUPERVISOR).get("/api/v1/tickets/" + foreignNew),
                as(AGENT_FOR_SUPERVISOR).get("/api/v1/tickets/" + foreignNew),
                as(STAFF)
                        .body(Map.of("technicianId", technician(0, A).toString()))
                        .post("/api/v1/tickets/" + foreignNew + "/assign"),
                as(STAFF).post("/api/v1/tickets/" + foreignAssigned + "/start"),
                as(SUPERVISOR).body(Map.of("reason", "x")).post("/api/v1/tickets/" + foreignNew + "/cancel"),
                as(STAFF).body(Map.of("body", "hello")).post("/api/v1/tickets/" + foreignNew + "/comments"),
                as(STAFF).get("/api/v1/tickets/" + foreignNew + "/comments"),
                as(SUPERVISOR).post("/api/v1/approvals/" + foreignApproval + "/approve"),
                as(SUPERVISOR).body(Map.of("reason", "x")).post("/api/v1/approvals/" + foreignApproval + "/reject"));

        for (Response response : responses) {
            assertThat(response.statusCode()).isEqualTo(404);
            assertThat(response.contentType()).startsWith("application/problem+json");
            assertThat(response.jsonPath().getString("type")).isEqualTo("urn:agentgate:problem:not-found");
        }
        assertThat(count("SELECT count(*) FROM audit_events WHERE tenant_id = ?", B))
                .isEqualTo(auditB);
        assertThat(count("SELECT count(*) FROM comments WHERE tenant_id = ?", B))
                .isZero();
    }

    @Test
    @DisplayName("AG-I02 lists, search, export, approvals and audit of tenant A contain no tenant B rows")
    void listsStayInTenant() {
        List<String> bIds = jdbcIds("SELECT id FROM tickets WHERE tenant_id = ?", B);

        List<String> listed =
                as(SUPERVISOR).get("/api/v1/tickets?size=50").jsonPath().getList("items.id");
        assertThat(listed).hasSize(20).doesNotContainAnyElementsOf(bIds);
        assertThat(as(SUPERVISOR).get("/api/v1/tickets?q=heat").jsonPath().<String>getList("items.id"))
                .isNotEmpty()
                .doesNotContainAnyElementsOf(bIds);
        String csv = as(STAFF).get("/api/v1/tickets/export.csv").asString();
        assertThat(csv).doesNotContain("Bluewater");
        bIds.forEach(id -> assertThat(csv).doesNotContain(id));
        assertThat(as(SUPERVISOR).get("/api/v1/approvals").jsonPath().<String>getList("ticketId"))
                .hasSize(3)
                .doesNotContainAnyElementsOf(bIds);
        assertThat(as(SUPERVISOR).get("/api/v1/audit?size=50").jsonPath().<String>getList("items.ticketId"))
                .doesNotContainAnyElementsOf(bIds);
        assertThat(as(SUPERVISOR)
                        .get("/api/v1/audit?ticketId=" + bIds.getFirst())
                        .jsonPath()
                        .getLong("totalItems"))
                .isZero();
    }

    private List<String> jdbcIds(String sql, UUID tenant) {
        return jdbc.sql(sql).param(tenant).query(UUID.class).list().stream()
                .map(UUID::toString)
                .toList();
    }
}

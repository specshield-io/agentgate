package com.specshield.agentgate.web;

import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_SUPERVISOR;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.REQUESTER;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.response.Response;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * AG-I01: every endpoint for every role, people and agents. Targets are the requester's own tickets in the right
 * status, so a 403 means the role is refused, not that the ticket is invisible or in the wrong state.
 */
class RbacMatrixIT extends ApiTestSupport {

    /** Expected status per persona, in the order REQUESTER, STAFF, SUPERVISOR, AGENT_FOR_STAFF, AGENT_FOR_SUPERVISOR. */
    enum Endpoint {
        LIST_TICKETS("GET /tickets", p -> as(p).get("/api/v1/tickets"), 200, 200, 200, 200, 200),
        CREATE_TICKET(
                "POST /tickets",
                p -> as(p).body(Map.of(
                                "title", "Leaking pipe under sink",
                                "description", "Synthetic.",
                                "priority", "HIGH",
                                "siteAddress", "1 Example Way"))
                        .post("/api/v1/tickets"),
                201,
                201,
                201,
                201,
                201),
        GET_TICKET("GET /tickets/{id}", p -> as(p).get("/api/v1/tickets/" + ticket(NEW_OWN)), 200, 200, 200, 200, 200),
        EXPORT("GET /tickets/export.csv", p -> as(p).get("/api/v1/tickets/export.csv"), 403, 200, 200, 200, 200),
        ASSIGN(
                "POST /tickets/{id}/assign",
                p -> as(p).body(Map.of("technicianId", technician(0, A).toString()))
                        .post("/api/v1/tickets/" + ticket(NEW_OWN) + "/assign"),
                403,
                200,
                200,
                200,
                200),
        START(
                "POST /tickets/{id}/start",
                p -> as(p).post("/api/v1/tickets/" + ticket(ASSIGNED_OWN) + "/start"),
                403,
                200,
                200,
                200,
                200),
        REQUEST_COMPLETION(
                "POST /tickets/{id}/request-completion",
                p -> as(p).body(Map.of("note", "Done."))
                        .post("/api/v1/tickets/" + ticket(IN_PROGRESS_OWN) + "/request-completion"),
                403,
                200,
                200,
                200,
                200),
        CANCEL(
                "POST /tickets/{id}/cancel",
                p -> as(p).body(Map.of("reason", "Not needed")).post("/api/v1/tickets/" + ticket(NEW_OWN) + "/cancel"),
                200,
                403,
                200,
                403,
                403),
        ADD_COMMENT(
                "POST /tickets/{id}/comments",
                p -> as(p).body(Map.of("body", "On my way.")).post("/api/v1/tickets/" + ticket(NEW_OWN) + "/comments"),
                201,
                201,
                201,
                201,
                201),
        LIST_COMMENTS(
                "GET /tickets/{id}/comments",
                p -> as(p).get("/api/v1/tickets/" + ticket(NEW_OWN) + "/comments"),
                200,
                200,
                200,
                200,
                200),
        LIST_APPROVALS("GET /approvals", p -> as(p).get("/api/v1/approvals?status=PENDING"), 403, 403, 200, 403, 403),
        APPROVE(
                "POST /approvals/{id}/approve",
                p -> as(p).post("/api/v1/approvals/" + approval(PENDING_OWN, A) + "/approve"),
                403,
                403,
                200,
                403,
                403),
        REJECT(
                "POST /approvals/{id}/reject",
                p -> as(p).body(Map.of("reason", "Photo missing"))
                        .post("/api/v1/approvals/" + approval(PENDING_OWN, A) + "/reject"),
                403,
                403,
                200,
                403,
                403),
        AUDIT("GET /audit", p -> as(p).get("/api/v1/audit"), 403, 403, 200, 403, 200);

        final String label;
        final Function<Persona, Response> call;
        final int[] expected;

        Endpoint(String label, Function<Persona, Response> call, int... expected) {
            this.label = label;
            this.call = call;
            this.expected = expected;
        }
    }

    static Stream<Arguments> matrix() {
        List<Persona> personas = List.of(REQUESTER, STAFF, SUPERVISOR, AGENT_FOR_STAFF, AGENT_FOR_SUPERVISOR);
        return Arrays.stream(Endpoint.values())
                .flatMap(e -> personas.stream().map(p -> Arguments.of(e.label, p, e, e.expected[personas.indexOf(p)])));
    }

    @ParameterizedTest(name = "AG-I01 {0} as {1} -> {3}")
    @MethodSource("matrix")
    @DisplayName("AG-I01 RBAC matrix: each endpoint x each role")
    void rbac(String label, Persona persona, Endpoint endpoint, int expected) {
        Response response = endpoint.call.apply(persona);

        assertThat(response.statusCode()).as(label + " as " + persona).isEqualTo(expected);
        if (expected == 403) {
            assertThat(response.contentType()).startsWith("application/problem+json");
            assertThat(response.jsonPath().getString("type")).isEqualTo("urn:agentgate:problem:forbidden");
        }
    }
}

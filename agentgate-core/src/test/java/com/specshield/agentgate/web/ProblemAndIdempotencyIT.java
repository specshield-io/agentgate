package com.specshield.agentgate.web;

import static com.specshield.agentgate.web.ApiTestSupport.Persona.AGENT_FOR_STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.REQUESTER;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.STAFF;
import static com.specshield.agentgate.web.ApiTestSupport.Persona.SUPERVISOR;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProblemAndIdempotencyIT extends ApiTestSupport {

    static final Map<String, Object> NEW_TICKET = Map.of(
            "title", "Gutter overflowing", "description", "Synthetic.", "priority", "LOW", "siteAddress", "3 Example");

    @Test
    @DisplayName("AG-I06 every error is application/problem+json with a stable type, status, title, detail, instance")
    void allErrorsAreProblems() {
        assertProblem(as(STAFF).body(Map.of("title", "x")).post("/api/v1/tickets"), 400, "validation-error");
        assertProblem(as(STAFF).body("{not json").post("/api/v1/tickets"), 400, "malformed-request");
        assertProblem(as(STAFF).get("/api/v1/tickets/not-a-uuid"), 400, "invalid-parameter");
        assertProblem(as(STAFF).get("/api/v1/tickets?status=UNKNOWN"), 400, "invalid-parameter");
        assertProblem(as(STAFF).get("/api/v1/tickets?size=0"), 400, "invalid-parameter");
        assertProblem(as(STAFF).get("/api/v1/tickets?page=-1"), 400, "invalid-parameter");
        assertProblem(as(STAFF).get("/api/v1/tickets?q=" + "a".repeat(201)), 400, "validation-error");
        assertProblem(given().get("/api/v1/tickets"), 403, "forbidden");
        assertProblem(as(REQUESTER).get("/api/v1/audit"), 403, "forbidden");
        assertProblem(as(REQUESTER).accept("text/csv").get("/api/v1/tickets/export.csv"), 403, "forbidden");
        assertProblem(as(STAFF).get("/api/v1/tickets/" + UUID.randomUUID()), 404, "not-found");
        assertProblem(
                as(STAFF)
                        .body(Map.of("technicianId", UUID.randomUUID().toString()))
                        .post("/api/v1/tickets/" + ticket(NEW_OWN) + "/assign"),
                404,
                "not-found");
        assertProblem(as(STAFF).delete("/api/v1/tickets/" + ticket(NEW_OWN)), 405, "method-not-allowed");
        assertProblem(
                as(STAFF).contentType(ContentType.TEXT).body("hello").post("/api/v1/tickets"),
                415,
                "unsupported-media-type");
        Response invalidState = as(STAFF).post("/api/v1/tickets/" + ticket(NEW_OWN) + "/start");
        assertProblem(invalidState, 409, "invalid-state");
        assertThat(invalidState.jsonPath().getString("currentStatus")).isEqualTo("NEW");
        assertProblem(
                as(STAFF)
                        .body(Map.of("reason", "Photo missing"))
                        .post("/api/v1/approvals/" + approval(PENDING_OWN, A) + "/reject"),
                403,
                "forbidden");
        assertProblem(
                as(SUPERVISOR)
                        .body(Map.of("reason", " "))
                        .post("/api/v1/approvals/" + approval(PENDING_OWN, A) + "/reject"),
                400,
                "validation-error");
        assertProblem(
                as(STAFF)
                        .header(IdempotencyFilter.HEADER, "short")
                        .body(NEW_TICKET)
                        .post("/api/v1/tickets"),
                400,
                "invalid-idempotency-key");
    }

    @Test
    @DisplayName("AG-I07 an idempotent create returns the same ticket on retry and creates it once")
    void idempotentCreate() {
        String key = "create-" + UUID.randomUUID();
        long before = count("SELECT count(*) FROM tickets");

        Response first = as(AGENT_FOR_STAFF)
                .header(IdempotencyFilter.HEADER, key)
                .body(NEW_TICKET)
                .post("/api/v1/tickets");
        Response retry = as(AGENT_FOR_STAFF)
                .header(IdempotencyFilter.HEADER, key)
                .body(NEW_TICKET)
                .post("/api/v1/tickets");

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(retry.statusCode()).isEqualTo(201);
        assertThat(retry.header(IdempotencyFilter.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(first.header(IdempotencyFilter.REPLAYED_HEADER)).isNull();
        assertThat(retry.jsonPath().getString("id")).isEqualTo(first.jsonPath().getString("id"));
        assertThat(retry.header("Location")).isEqualTo(first.header("Location"));
        assertThat(count("SELECT count(*) FROM tickets")).isEqualTo(before + 1);
        assertThat(count(
                        "SELECT count(*) FROM audit_events WHERE ticket_id = ?",
                        UUID.fromString(first.jsonPath().getString("id"))))
                .isEqualTo(1);

        // Same key, different body: refused, nothing created.
        Response reused = as(AGENT_FOR_STAFF)
                .header(IdempotencyFilter.HEADER, key)
                .body(Map.of("title", "Something else", "priority", "LOW", "siteAddress", "4 Example"))
                .post("/api/v1/tickets");
        assertProblem(reused, 422, "idempotency-key-reuse");

        // Keys are per caller: the same key from the person (not the agent) is a different request.
        Response otherCaller =
                as(STAFF).header(IdempotencyFilter.HEADER, key).body(NEW_TICKET).post("/api/v1/tickets");
        assertThat(otherCaller.statusCode()).isEqualTo(201);
        assertThat(otherCaller.jsonPath().getString("id"))
                .isNotEqualTo(first.jsonPath().getString("id"));
        assertThat(count("SELECT count(*) FROM tickets")).isEqualTo(before + 2);
    }

    @Test
    @DisplayName("an idempotent comment is added once; a failed request is not stored and may be retried")
    void idempotentComment() {
        String key = "comment-" + UUID.randomUUID();
        String path = "/api/v1/tickets/" + ticket(NEW_OWN) + "/comments";

        Response first = as(STAFF)
                .header(IdempotencyFilter.HEADER, key)
                .body(Map.of("body", "Parts ordered."))
                .post(path);
        Response retry = as(STAFF)
                .header(IdempotencyFilter.HEADER, key)
                .body(Map.of("body", "Parts ordered."))
                .post(path);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(retry.jsonPath().getString("id")).isEqualTo(first.jsonPath().getString("id"));
        assertThat(count("SELECT count(*) FROM comments WHERE ticket_id = ?", ticket(NEW_OWN)))
                .isEqualTo(1);

        // 4xx responses are stored like Ledgerline: a retry with the same key replays the same 404.
        String missing = "/api/v1/tickets/" + UUID.randomUUID() + "/comments";
        String key404 = "missing-" + UUID.randomUUID();
        assertProblem(
                as(STAFF)
                        .header(IdempotencyFilter.HEADER, key404)
                        .body(Map.of("body", "x"))
                        .post(missing),
                404,
                "not-found");
        Response replayed404 = as(STAFF)
                .header(IdempotencyFilter.HEADER, key404)
                .body(Map.of("body", "x"))
                .post(missing);
        assertProblem(replayed404, 404, "not-found");
        assertThat(replayed404.header(IdempotencyFilter.REPLAYED_HEADER)).isEqualTo("true");
    }

    @Test
    @DisplayName("the correlation id is echoed (or generated) and stored on the audit event")
    void correlationId() {
        Response created = as(STAFF)
                .header("X-Correlation-Id", "corr-test-0001")
                .body(NEW_TICKET)
                .post("/api/v1/tickets");
        assertThat(created.header("X-Correlation-Id")).isEqualTo("corr-test-0001");
        assertThat(jdbc.sql("SELECT correlation_id FROM audit_events WHERE ticket_id = ?")
                        .param(UUID.fromString(created.jsonPath().getString("id")))
                        .query(String.class)
                        .single())
                .isEqualTo("corr-test-0001");

        String generated = as(STAFF)
                .header("X-Correlation-Id", "not safe <script>")
                .get("/api/v1/tickets")
                .header("X-Correlation-Id");
        assertThat(generated).matches("[0-9a-f-]{36}");
    }

    static void assertProblem(Response response, int status, String slug) {
        assertThat(response.statusCode()).as(response.asString()).isEqualTo(status);
        assertThat(response.contentType()).startsWith("application/problem+json");
        assertThat(response.jsonPath().getString("type")).isEqualTo("urn:agentgate:problem:" + slug);
        assertThat(response.jsonPath().getInt("status")).isEqualTo(status);
        assertThat(response.jsonPath().getString("title")).isNotBlank();
        assertThat(response.jsonPath().getString("detail")).isNotBlank();
        assertThat(response.jsonPath().getString("instance")).startsWith("/api/v1/");
        assertThat(response.asString()).doesNotContain("Exception").doesNotContain("at com.");
    }
}

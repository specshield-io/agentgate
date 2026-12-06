package com.specshield.agentgate;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Writes the live OpenAPI document to docs/openapi.json (path from the failsafe system property
 * {@code agentgate.openapi.output}). CI fails if the committed file differs from the generated one, and runs
 * openapi-diff against main on pull requests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresContainerConfig.class)
class OpenApiDocIT {

    @LocalServerPort
    int port;

    @Test
    @DisplayName("generate docs/openapi.json describing every endpoint")
    void generateOpenApiDocument() throws IOException {
        RestAssured.port = port;
        String document =
                given().get("/v3/api-docs").then().statusCode(200).extract().asString();

        Map<String, Object> paths = given().get("/v3/api-docs").path("paths");
        assertThat(paths)
                .containsOnlyKeys(
                        "/api/v1/meta",
                        "/api/v1/tickets",
                        "/api/v1/tickets/{id}",
                        "/api/v1/tickets/export.csv",
                        "/api/v1/tickets/{id}/assign",
                        "/api/v1/tickets/{id}/start",
                        "/api/v1/tickets/{id}/request-completion",
                        "/api/v1/tickets/{id}/cancel",
                        "/api/v1/tickets/{id}/comments",
                        "/api/v1/approvals",
                        "/api/v1/approvals/{id}/approve",
                        "/api/v1/approvals/{id}/reject",
                        "/api/v1/audit",
                        "/api/v1/audit/export.csv",
                        "/api/v1/agent-activity",
                        "/api/v1/me",
                        "/api/v1/people",
                        "/api/v1/technicians",
                        "/api/v1/tickets/{id}/history",
                        "/api/v1/settings/agent-access",
                        "/api/v1/playground",
                        "/api/v1/playground/runs",
                        "/mcp-manifest");
        // The caller comes from the token: no operation documents an "actor" parameter.
        assertThat(document).doesNotContain("\"name\" : \"actor\"");
        assertThat(document).contains("application/problem+json").contains("\"url\" : \"/\"");

        String output = System.getProperty("agentgate.openapi.output");
        assertThat(output).as("failsafe sets agentgate.openapi.output").isNotBlank();
        Path file = Path.of(output).toAbsolutePath().normalize();
        Files.createDirectories(file.getParent());
        Files.writeString(file, document.endsWith("\n") ? document : document + "\n", StandardCharsets.UTF_8);
    }
}

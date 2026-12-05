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
        assertThat(paths).containsOnlyKeys("/api/v1/meta");
        assertThat(document).contains("application/problem+json").contains("\"url\" : \"/\"");

        String output = System.getProperty("agentgate.openapi.output");
        assertThat(output).as("failsafe sets agentgate.openapi.output").isNotBlank();
        Path file = Path.of(output).toAbsolutePath().normalize();
        Files.createDirectories(file.getParent());
        Files.writeString(file, document.endsWith("\n") ? document : document + "\n", StandardCharsets.UTF_8);
    }
}

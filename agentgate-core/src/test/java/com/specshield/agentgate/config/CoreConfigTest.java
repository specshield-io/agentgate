package com.specshield.agentgate.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.time.Clock;
import java.time.ZoneOffset;
import javax.sql.DataSource;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CoreConfigTest {

    @Test
    @DisplayName("the production clock is UTC")
    void clockIsUtc() {
        Clock clock = new ClockConfig().clock();
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    @DisplayName("ShedLock uses the JDBC provider")
    void shedLockProvider() {
        assertThat(new ShedLockConfig().lockProvider(mock(DataSource.class)))
                .isInstanceOf(JdbcTemplateLockProvider.class);
    }

    @Test
    @DisplayName("the OpenAPI document has a fixed relative server, a bearer scheme and a problem default response")
    void openApiDocument() {
        OpenApiConfig config = new OpenApiConfig();
        OpenAPI api = config.agentGateOpenApi();
        api.paths(new Paths().addPathItem("/x", new PathItem().get(new Operation().responses(new ApiResponses()))));

        config.problemDetailsCustomizer().customise(api);

        assertThat(api.getServers())
                .singleElement()
                .satisfies(s -> assertThat(s.getUrl()).isEqualTo("/"));
        assertThat(api.getComponents().getSecuritySchemes()).containsKey(OpenApiConfig.BEARER);
        assertThat(api.getComponents().getSchemas()).containsKey("Problem");
        assertThat(api.getPaths()
                        .get("/x")
                        .getGet()
                        .getResponses()
                        .get("default")
                        .getContent())
                .containsKey("application/problem+json");
    }

    @Test
    @DisplayName("the problem customizer copes with a document without paths")
    void openApiWithoutPaths() {
        OpenApiConfig config = new OpenApiConfig();
        OpenAPI api = config.agentGateOpenApi();
        config.problemDetailsCustomizer().customise(api);
        assertThat(api.getComponents().getSchemas()).containsKey("Problem");
    }
}

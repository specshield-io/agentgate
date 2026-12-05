package com.specshield.agentgate.config;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.web.ProblemTypes;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    public static final String BEARER = "bearer";

    static {
        // The Actor argument of controller methods comes from the bearer token, not from the request.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(Actor.class);
    }

    @Bean
    OpenAPI agentGateOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("AgentGate API")
                        .version("v1")
                        .description("""
                                Service operations for a small field-service company (tickets, technicians, \
                                approvals), for people and for AI agents. SpecShield Labs internal demonstration: \
                                synthetic data only. Protected endpoints need an OAuth 2.1 bearer token (JWT) from the \
                                AgentGate authorization server. Every error is RFC 9457 `application/problem+json`.""")
                        .license(new License().name("Apache-2.0").url("https://www.apache.org/licenses/LICENSE-2.0")))
                // A fixed, relative server keeps the generated document identical across runs and environments.
                .servers(List.of(new Server().url("/").description("This deployment")))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("Access token from the AgentGate authorization server.")));
    }

    /** Declares the RFC 9457 problem schema and adds it as the {@code default} response of every operation. */
    @Bean
    OpenApiCustomizer problemDetailsCustomizer() {
        return openApi -> {
            Schema<Object> problem = new ObjectSchema()
                    .description("RFC 9457 problem details. Branch on `type`, never on `title` or `detail`.")
                    .addProperty("type", new StringSchema().format("uri").example("urn:agentgate:problem:not-found"))
                    .addProperty("title", new StringSchema().example("Not Found"))
                    .addProperty("status", new IntegerSchema().format("int32").example(404))
                    .addProperty("detail", new StringSchema())
                    .addProperty("instance", new StringSchema().format("uri-reference"))
                    .required(List.of("type", "title", "status", "detail", "instance"));
            problem.setAdditionalProperties(true);
            openApi.getComponents().addSchemas(ProblemTypes.SCHEMA_NAME, problem);
            ApiResponse defaultError = new ApiResponse()
                    .description("Error")
                    .content(new Content()
                            .addMediaType(
                                    "application/problem+json",
                                    new MediaType().schema(new Schema<>().$ref(ProblemTypes.SCHEMA_REF))));
            if (openApi.getPaths() != null) {
                openApi.getPaths()
                        .values()
                        .forEach(path -> path.readOperations()
                                .forEach(op -> op.getResponses().addApiResponse("default", defaultError)));
            }
        };
    }
}

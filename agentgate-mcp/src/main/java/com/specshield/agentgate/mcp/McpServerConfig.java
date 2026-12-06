package com.specshield.agentgate.mcp;

import com.specshield.agentgate.web.CallerSource;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import java.util.List;
import org.springframework.ai.mcp.customizer.McpStatelessSyncServerCustomizer;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the MCP server (Spring AI 2.0, stateless Streamable HTTP at {@code /mcp}): the transport, so that each request's
 * caller travels to the tools ({@link McpCallContext}); the six tools; two resources; one prompt. Spring AI builds the
 * server from these beans, with name, version and instructions from {@code spring.ai.mcp.server.*}.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(McpProperties.class)
public class McpServerConfig {

    /** Replaces Spring AI's default transport (same endpoint and JSON mapper) to add the caller context extractor. */
    @Bean
    WebMvcStatelessServerTransport webMvcStatelessServerTransport(
            JsonMapper jsonMapper,
            @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}") String endpoint,
            CallerSource callers) {
        return WebMvcStatelessServerTransport.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(endpoint)
                .contextExtractor(McpCallContext.extractor(callers))
                .build();
    }

    /**
     * Tool arguments are validated by {@link ToolExecutor} (after the scope check, with {@code validation: ...} messages
     * that name the field), so the SDK's own validation, which answers in another format, is switched off. Tool names
     * are checked strictly.
     */
    @Bean
    McpStatelessSyncServerCustomizer agentGateServerCustomizer() {
        return spec -> spec.validateToolInputs(false).strictToolNameValidation(true);
    }

    /**
     * The six tools. Spring AI collects beans of type {@code List<SyncToolSpecification>} (not single specifications),
     * so tools, resources and prompts are each one list bean.
     */
    @Bean
    List<McpStatelessServerFeatures.SyncToolSpecification> agentGateTools(TicketTools tools, ToolExecutor executor) {
        return tools.tools().stream().map(executor::specification).toList();
    }

    @Bean
    List<McpStatelessServerFeatures.SyncResourceSpecification> agentGateResources(JsonMapper jsonMapper) {
        return List.of(AgentResources.ticketSchema(jsonMapper), AgentResources.agentRules());
    }

    @Bean
    List<McpStatelessServerFeatures.SyncPromptSpecification> agentGatePrompts() {
        return List.of(AgentPrompts.triage());
    }
}

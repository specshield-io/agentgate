package com.specshield.agentgate;

import com.specshield.agentgate.web.CallerSource;
import java.util.Optional;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * agentgate-core + agentgate-mcp without the app's security: tests here call the tool handlers directly with a caller
 * in the MCP transport context. HTTP, JWTs and the contract over Streamable HTTP are tested in agentgate-app.
 */
@SpringBootApplication
public class McpTestApplication {

    /** Metrics without the actuator: the anomaly counter registers here. */
    @Bean
    io.micrometer.core.instrument.simple.SimpleMeterRegistry meterRegistry() {
        return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    }

    /** No HTTP caller in these tests; the context passed to each tool carries it. */
    @Bean
    CallerSource callerSource() {
        return request -> Optional.empty();
    }
}

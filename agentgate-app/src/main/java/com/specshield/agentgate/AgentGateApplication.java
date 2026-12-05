package com.specshield.agentgate;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** AgentGate: agentgate-core (REST, portal), agentgate-mcp (/mcp) and agentgate-playground in one deployable. */
@SpringBootApplication
public class AgentGateApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentGateApplication.class, args);
    }
}

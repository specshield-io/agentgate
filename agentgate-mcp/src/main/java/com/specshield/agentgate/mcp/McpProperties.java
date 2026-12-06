package com.specshield.agentgate.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP server settings ({@code agentgate.mcp.*}).
 *
 * @param reviewUrlBase where a supervisor reviews a completion request; the approval id is appended
 */
@ConfigurationProperties("agentgate.mcp")
public record McpProperties(String reviewUrlBase) {

    public McpProperties {
        reviewUrlBase = reviewUrlBase == null || reviewUrlBase.isBlank()
                ? "http://127.0.0.1:8080/approvals/"
                : (reviewUrlBase.endsWith("/") ? reviewUrlBase : reviewUrlBase + "/");
    }
}

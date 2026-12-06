package com.specshield.agentgate.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP server settings ({@code agentgate.mcp.*}).
 *
 * @param reviewUrlBase where a supervisor reviews a completion request; the approval id is appended
 * @param callsPerMinute tool calls per minute for one client acting for one user (default 30)
 * @param writesPerMinute write tool calls per minute for one client acting for one user (default 5)
 */
@ConfigurationProperties("agentgate.mcp")
public record McpProperties(String reviewUrlBase, Integer callsPerMinute, Integer writesPerMinute) {

    public McpProperties {
        reviewUrlBase = reviewUrlBase == null || reviewUrlBase.isBlank()
                ? "http://127.0.0.1:8080/approvals/"
                : (reviewUrlBase.endsWith("/") ? reviewUrlBase : reviewUrlBase + "/");
        callsPerMinute = positive(callsPerMinute, 30, "callsPerMinute");
        writesPerMinute = positive(writesPerMinute, 5, "writesPerMinute");
    }

    private static int positive(Integer value, int fallback, String name) {
        if (value == null) {
            return fallback;
        }
        if (value < 1) {
            throw new IllegalArgumentException("agentgate.mcp." + name + " must be at least 1");
        }
        return value;
    }
}

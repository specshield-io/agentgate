/**
 * The MCP server: tools, resources and prompts for AI agents, over Streamable HTTP at {@code /mcp} (stateless).
 *
 * <p>Agents are untrusted callers (AGENTS.md, section 2). Every tool call runs as an AGENT {@code Actor} built from the
 * bearer token, checks the tool's scope, validates its arguments against the tool's own input schema, and then calls
 * the same application services and policies as the REST API. Nothing here reaches an approval decision.
 */
package com.specshield.agentgate.mcp;

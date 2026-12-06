---
status: accepted
date: 2026-12-07
decision-makers: SpecShield Labs engineering
---

# ADR 0009: Expose agent access through MCP, not bespoke function-calling APIs

## Context and Problem Statement

AgentGate's point is that AI agents can work on tickets safely. Agents could reach the service in two ways: through
a standard protocol any client speaks (the Model Context Protocol), or through function definitions we publish per
vendor (OpenAI-style function JSON, Anthropic tool definitions, a LangChain toolkit) that each customer wires to our
REST API with their own credentials. Which surface do we build and secure?

## Decision Drivers

* One place to enforce the agent rules: scopes, the untrusted-content envelope, rate limits, the kill switch and the
  agent audit (ADR 0006). Every extra surface is another place to forget one.
* The caller must be identifiable as an AGENT, with its client id, in every audit row (ADR 0003).
* Clients we do not control (Claude, Cursor, MCP Inspector, the Messages API's MCP connector) should connect without
  code from us.
* Tool definitions are an attack surface (tool poisoning, rug pulls) and should be pinned and published.

## Considered Options

* MCP server (Streamable HTTP) in front of the application services.
* Bespoke function definitions per vendor, executed by the customer's code against the REST API.
* Both.

## Decision Outcome

Chosen: **an MCP server**, `agentgate-mcp`, stateless Streamable HTTP at `/mcp`, protocol revision 2025-11-25.
Six tools, two resources and one prompt (ADR 0005). Every tool call goes through `ToolExecutor`'s guard sequence and
the same application services and policies as REST (AG-A01: the MCP module may not touch persistence). The REST API
stays the interface for people and the portal; it is not documented as an agent interface.

### Consequences

* Good: discovery, authorization (Protected Resource Metadata, RFC 8707 audiences), tool schemas and annotations come
  from the specification, so standard clients connect with configuration only (README, "Connect your own MCP client").
* Good: the guardrails exist once. Tests target one surface: McpToolsIT, McpContractIT (the MCP Java SDK client),
  AgentGuardrailsIT, the Playwright scripted agent (AG-E02, AG-E03) and the evals (AG-V01).
* Good: the tool definitions are data we can hash, lock (`tool-manifest.lock`, AG-M02) and publish (`/mcp-manifest`,
  ADR 0012).
* Bad: MCP is young; the specification revises authorization and transport between revisions. We target one revision
  and test it with the official Java SDK client; a new revision is a planned upgrade, not automatic.
* Bad: clients without MCP support (plain function-calling code) need an MCP client library or the REST API with a
  user token, and then lose the agent-specific guardrails. We accept that: an unguarded agent surface is what this
  project argues against.
* Neutral: Spring AI 2.0.3 / MCP Java SDK 2.1.0 implement the server; the tool handlers are ours.

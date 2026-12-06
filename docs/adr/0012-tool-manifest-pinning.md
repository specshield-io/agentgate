---
status: accepted
date: 2026-12-07
decision-makers: SpecShield Labs engineering
---

# ADR 0012: Pinning the MCP tool definitions

## Context and Problem Statement

An MCP client shows the model each tool's name, description and schemas. Whoever controls that text steers the agent:
a poisoned description can tell it to exfiltrate data, and a server that changes a tool after the user approved it
(a "rug pull") gets behaviour the user never agreed to. How do we make our tool definitions reviewable, stable, and
checkable by clients?

## Decision Drivers

* Any change to what agents are told must be a deliberate, reviewed change in a pull request.
* A client must be able to check, at any time, that the tools it is served are the ones it pinned.
* No secrets or tenant data in tool definitions.

## Decision Outcome

* **A lock file.** `agentgate-mcp/src/main/resources/tool-manifest.lock` holds a SHA-256 per tool over a canonical
  form of its definition (name, title, description, input and output schemas, annotations; key order, tool order and
  nulls do not matter). `ToolManifestTest` (AG-M02) fails the build when a served definition does not match. Updating
  the lock is a separate, visible step (AGENTS.md section 5) in the same PR as the change, so a reviewer sees both.
* **A public manifest.** `GET /mcp-manifest` (no token) returns the same hashes. AgentGuardrailsIT checks that they
  match the lock and the tools actually served at `/mcp`, so a client (or a monitor) can pin the hashes and alert on
  any change.
* **Static text only.** Tool descriptions are constants in code, never built from data, configuration or tenant
  input; ticket text reaches the agent only as tool output, inside the untrusted-content envelope (ADR 0006).

### Consequences

* Good: tool poisoning needs a reviewed code change and a lock update in the same PR; a rug pull is visible to any
  client that pins `/mcp-manifest`.
* Good: the evals (ADR 0013) run against pinned definitions, so a score belongs to a known tool surface.
* Bad: wording fixes in a description also need a lock update. Intended.
* Bad: clients do not yet pin tool hashes by themselves; the manifest helps only clients or monitors that check it.
  The MCP specification has no standard for this today.

---
status: accepted
date: 2026-12-07
decision-makers: SpecShield Labs engineering
---

# ADR 0010: The OAuth resource-server design for agents

## Context and Problem Statement

ADR 0004 chose the resources (`/api` and `/mcp`), audiences and client registration. This ADR records the resource
server's side as a whole, as built through B3 to B7: how a request becomes a caller, what each check prevents, and
why the MCP endpoint never forwards a token. It is the reference for the threat model in the README.

## Decision Drivers

* No confused deputy: a token minted for one resource or one tenant must be useless anywhere else.
* No token passthrough: the MCP server must never present the agent's token to another service.
* Least privilege per tool and per run; short-lived tokens.
* Failures must tell a standard MCP client what to do (RFC 9728 metadata, `WWW-Authenticate`), and nothing more.

## Decision Outcome

`agentgate-app` is an OAuth 2.1 resource server for two resources, each validated on its own:

1. **Signature and claims.** RS256 against the authorization server's JWKS, expiry, issuer, and an audience of
   exactly the resource being called (`<public url>/api` or `<public url>/mcp`). A valid token for the other
   resource is 401 (AG-S03); expired, wrong issuer, `alg: none` and malformed tokens are 401 (AG-S04).
2. **Discovery.** A 401 on `/mcp` carries `resource_metadata` and the needed `scope` in `WWW-Authenticate` (AG-S01);
   the Protected Resource Metadata names the resource, the authorization server, the scopes and header-only bearer
   use (AG-S02).
3. **Scopes per operation.** `tickets:read`, `tickets:write`, `tickets:assign`; a missing scope is 403
   `insufficient_scope` naming it on REST (AG-S05) and an `insufficient_scope:` tool result on MCP (AG-M06).
   Approval decisions and the kill switch have no scope an agent can hold: they need a HUMAN supervisor (AG-U03,
   AG-M08).
4. **Caller.** Tenant, user and client id from the token; role from the directory, not the token; on `/mcp` the
   caller is always an AGENT (ADR 0003). A tenant's ids from another tenant are 404, never 403 (AG-I02).
5. **Browser origin.** `/mcp` refuses `Origin` headers outside the allowlist, even with a valid token (AG-S06).
6. **No passthrough.** `agentgate-mcp` makes no outbound HTTP calls (AG-S07, an ArchUnit rule). Tools call the
   application services in-process; there is no downstream token to leak.

Tokens live 10 minutes; refresh tokens rotate (8 h). The playground mints a fresh client-credentials token per run,
audience `/mcp`, `tickets:read tickets:write` only, for the `demo-public` staff operator (AG-P06).

### Consequences

* Good: each row of the README's STRIDE table maps to one of the checks above and its test.
* Good: standard MCP clients complete discovery, registration and sign-in without custom code (AG-S08).
* Bad: two audiences mean two tokens for a client that wants both REST and MCP. Intended: an agent has no business
  on `/api`.
* Bad: the authorization server keeps clients, consents and keys in memory (ADR 0004); a restart signs everyone out.
* Neutral: `AGENTGATE_PUBLIC_URL` defines the audiences, so the public URL is configuration that must be right in
  every environment (the evals set it to their tunnel, ADR 0013).

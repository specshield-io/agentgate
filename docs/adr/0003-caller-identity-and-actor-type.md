---
status: accepted
date: 2026-12-06
decision-makers: SpecShield Labs engineering
---

# ADR 0003: Caller identity, and HUMAN versus AGENT, from the OAuth client

## Context and Problem Statement

The REST API (B2) and the MCP server (B4) serve people and AI agents. The rules differ: only a HUMAN supervisor may
decide an approval, only a HUMAN may cancel, and every agent action must be audited as AGENT with its OAuth client. How
does the API know, for each request, the tenant, the user, the role and whether a person or an agent is calling, in a
way that a caller cannot forge?

## Decision Drivers

* An agent must not be able to claim to be a person, or a higher role, by choosing what it puts in a request.
* The same answer for REST and MCP, computed once.
* Roles change in the directory without re-issuing tokens.
* Core (the library) should not depend on Spring Security.

## Considered Options

* Actor type from the OAuth client id; tenant and user from token claims; role from the directory (chosen)
* An `actor_type` (and `role`) claim set by the authorization server
* A request header or body field saying who is calling

## Decision Outcome

Chosen option: **actor type from the client id, role from the directory**.

* The access token carries `sub` (the user, a UUID), `tenant_id` and `client_id`, all signed by the authorization
  server. The authorization server issues them from B3.
* A token is HUMAN only if `client_id` is a configured first-party human interface
  (`agentgate.security.human-client-ids`, default `agentgate-portal`). Every other client is an AGENT acting for the
  user. A new client is therefore an agent unless someone adds it to that list on purpose.
* The role comes from the `users` table of the tenant, not from the token. A token whose user is not in its tenant, or
  that has no tenant or user (such as a client-credentials token), gets 403 on the ticket API.
* `agentgate-app` maps the JWT to a `Caller` (`config.JwtCallerSource`); core turns it into a domain `Actor` with the
  directory role (`application.Callers`) and passes it to controllers. Core depends only on the `web.CallerSource`
  interface.
* Scopes (`tickets:read`, `tickets:write`, `tickets:assign`) gate endpoints in `config.SecurityConfig`. No scope grants
  an approval decision: that needs a HUMAN SUPERVISOR, whatever the scopes.

### Consequences

* Good: an agent cannot become HUMAN or SUPERVISOR by anything it sends; it would need a token issued to the portal
  client.
* Good: the audit trail's actor type and client id come from the same place for REST and MCP.
* Bad: the portal client's credentials are the trust anchor for HUMAN. They must be protected like an admin credential
  (B3: authorization code with PKCE, no client credentials grant for the portal).
* Bad: a role change applies on the next request, but a token for a user who was removed still authenticates; it gets
  403 because the directory lookup fails.

## Pros and Cons of the Options

### An actor type claim set by the authorization server

* Good: explicit in the token.
* Bad: it moves the decision into token customisation, where a mistake makes every client HUMAN. The client id is
  already there and cannot be wrong about which client asked for the token.

### A request header or body field

* Bad: the caller chooses it. Rejected.

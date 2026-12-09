---
status: accepted
date: 2026-12-06
decision-makers: SpecShield Labs engineering
---

# ADR 0004: Audience-bound tokens per resource, and how MCP clients register

## Context and Problem Statement

AgentGate exposes two protected resources: the MCP endpoint (`<public URL>/mcp`, for AI agents) and the REST API
(`<public URL>/api`, for the portal and other clients). The MCP authorization specification (revision 2025-11-25)
requires OAuth 2.1 with PKCE, resource indicators (RFC 8707), audience validation without token passthrough, Protected
Resource Metadata (RFC 9728) and a way for clients the server has never seen (Claude, Cursor, MCP Inspector) to
register. Which tokens does each resource accept, and how does an unknown MCP client get a client id?

## Decision Drivers

* A token obtained for one resource must be useless at the other (and anywhere else).
* Standard MCP clients must connect with no manual set-up.
* Clients the server has never seen are untrusted: they get only the MCP resource, the three ticket scopes, PKCE and an
  explicit consent screen.
* Demo simplicity: no database for the authorization server.

## Decision Outcome

**Audience.** Every authorization and token request must carry exactly one `resource` parameter the client is allowed
to use, otherwise `invalid_target`. The access token's `aud` is that resource; a refresh keeps it and refuses another.
The resource server has one JWT decoder per resource and accepts a token only if `aud` is exactly that resource (one
value, string equality). Spring Authorization Server has no RFC 8707 support, so the check is in
`AuthorizationRequestValidator` (authorization endpoint) and `AccessTokenCustomizer` (token endpoint).

| Client | Kind | Grants | Resource | Consent | Actor |
|---|---|---|---|---|---|
| `agentgate-portal` | public, PKCE | authorization code, refresh | `/api` | no (first party) | HUMAN |
| `agentgate-playground` | confidential | client credentials | `/mcp` | n/a | AGENT, as the `demo-public` staff operator (B7, [ADR 0008](0008-agent-playground.md)); `tickets:read tickets:write` only |
| MCP clients | public, PKCE | authorization code, refresh | `/mcp` | yes | AGENT |

**Registration.** Both methods the specification describes, advertised in the authorization server metadata:

1. **Client ID Metadata Documents** (`client_id_metadata_document_supported: true`), which the 2025-11-25 revision
   recommends: an https client id is fetched and validated (the document's `client_id` equals its URL, `client_name`,
   `redirect_uris` of https, loopback http or private-use schemes, public client, authorization code). Fetching is
   guarded against SSRF: https on port 443 only, every resolved address must be public, no redirects, 5 s timeouts,
   5 KiB cap; documents cached per `Cache-Control` (30 s to 10 min), failures for 30 s.
2. **Dynamic Client Registration** (RFC 7591, open, at `/oauth2/register`) for clients that do not support metadata
   documents yet. The requested registration is narrowed, not trusted: authorization code and refresh only, ticket
   scopes only, PKCE and consent always. Registrations are kept in memory (oldest of 500 evicted).

Both produce a client with the same policy (`ClientPolicy.mcpClient`). The consent screen shows the client name, the
client id and the redirect host, warns when the client only returns to localhost, and states what the client can
never do.

**Discovery.** The resource server serves Protected Resource Metadata at `/.well-known/oauth-protected-resource` and
`/.well-known/oauth-protected-resource/mcp` (the MCP resource) and `/.well-known/oauth-protected-resource/api`. A 401
on `/mcp` names the root document in `WWW-Authenticate: Bearer resource_metadata="...", scope="tickets:read"`; a 403
for a missing scope carries `error="insufficient_scope"` and the scope the path needs.

**Origin.** `/mcp` refuses requests whose `Origin` is present and not on the allowlist (403), as the Streamable HTTP
transport requires; non-browser clients send no `Origin` and pass.

**Tokens and keys.** RS256 JWTs, 10 minutes. Refresh tokens rotate on every use and end 8 hours after sign-in, also
for public clients (OAuth 2.1 allows refresh tokens for public clients when they rotate). Signing keys rotate daily; the
previous key stays published for an hour, longer than any access token lives.

### Consequences

* Good: a stolen MCP token cannot call the REST API and vice versa; there is no path for a token to travel on.
* Good: MCP clients that support either registration method connect without set-up.
* Bad (demo limitation): authorizations, consents, dynamic registrations and signing keys live in memory. A restart of
  the authorization server signs everyone out and MCP clients registered dynamically must register again.
* Bad: the root metadata document describes the MCP resource although RFC 9728 derives the resource from the
  well-known path; the root URL is the one the MCP specification's challenge example uses and clients follow the
  `resource_metadata` URL, so we accept the mismatch. The path-inserted documents follow RFC 9728 exactly.
* Known limitation (resolved December 9, 2026): the metadata document fetcher checked resolved addresses before
  connecting, but resolved again to connect, so DNS rebinding was possible in principle. It now resolves once
  (`PublicAddressResolver`, an Apache HttpClient 5 `DnsResolver`), refuses unless every address is public, and connects
  only to those checked addresses; TLS still verifies the certificate against the URL's host name.

## More Information

* MCP authorization, revision 2025-11-25: https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization
* RFC 8707 (resource indicators), RFC 9728 (protected resource metadata), RFC 7591 (dynamic client registration).
* Tests: AG-S01 to AG-S07 (`ResourceServerSecurityIT`, agentgate-app), AG-S08 and the registration flows
  (`AuthServerApplicationIT`, auth-server).

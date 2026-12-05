# AgentGate

**An internal engineering demonstration by SpecShield Labs.** AgentGate is an AI-ready service-operations API for a
small, fictional US field-service company: people raise and work service tickets, and AI agents can search, create and
triage them through a secured [MCP](https://modelcontextprotocol.io/) server. Agents can never approve, close or delete
anything: a human supervisor decides.

> Synthetic data only. Not a production system. Every number in this repository comes from a run you can reproduce
> here; anything not measured is not stated.

## Status

Built so far: the **repository bootstrap (B0)**, **domain, tenancy and audit (B1)** and the **REST API (B2)**. What exists today:

| Area | State |
|---|---|
| Domain | Tickets (`FS-1001`...), state machine NEW → ASSIGNED → IN_PROGRESS → COMPLETION_REQUESTED → CLOSED (or CANCELLED), completion approvals decided only by a human supervisor, audit event per change |
| Data | PostgreSQL 17 via Flyway; `tenant_id` on every table, tenant-scoped repositories, append-only audit ([ADR 0002](docs/adr/0002-tenant-isolation-and-append-only-audit.md)); synthetic demo seed of 2 tenants and 40 tickets |
| Build | Maven multi-module, Java 25, Spring Boot 4.1.3, `./mvnw verify` with unit, integration and architecture tests |
| REST API | Tickets (search with full text and paging, create, assign, start, request completion, cancel, comments), approvals (human supervisors only), audit trail, CSV export; `Idempotency-Key` on creates; RFC 9457 problem+json for every error; OpenAPI at `/v3/api-docs` ([docs/openapi.json](docs/openapi.json)) |
| Security | Deny by default; bearer JWT (signature, expiry, issuer) on `/api/**` and `/mcp`; scopes per endpoint; caller (tenant, user, HUMAN or AGENT) from the token, role from the directory ([ADR 0003](docs/adr/0003-caller-identity-and-actor-type.md)) |
| MCP server | Streamable HTTP at `/mcp`, stateless, server `agentgate`; **no tools, resources or prompts yet** |
| Auth server | Spring Authorization Server with one client-credentials client (`agentgate-playground`) |
| Playground | Anthropic client wiring only, off by default |
| Portal | Placeholder page only |

Not built yet, in order: user sign-in with demo personas and tokens that carry `tenant_id` and `client_id`, audience-bound tokens, Protected
Resource Metadata and the `Origin` check (B3), MCP tools (B4), guardrails (B5), the portal (B6), the playground (B7) and
evals (B8). Until B3, the app accepts any unexpired token from its issuer: audience binding is not in place yet.

## Modules

```
agentgate-core/        Domain, application services, REST API, persistence (Flyway), portal static files
agentgate-mcp/         MCP server (Spring AI 2.0.3, Streamable HTTP); calls core application services only (AG-A01)
agentgate-playground/  Agent playground backend; the only module that may use the Anthropic SDK (AG-A02)
agentgate-app/         The Spring Boot application (core + mcp + playground), OAuth 2.1 resource server, port 8080
auth-server/           OAuth 2.1 authorization server (Spring Authorization Server), port 9000
```

Conventions, architecture rules and the Definition of Done are in [AGENTS.md](AGENTS.md).

### Versions and why

| Component | Version | Note |
|---|---|---|
| Spring Boot | 4.1.3 | Spring AI 2.0.3 is built against Boot 4.1.3 (checked in its published POMs) |
| Spring AI | 2.0.3 | Latest 2.0.x on Maven Central on 2026-12-05; brings MCP Java SDK 2.1.0 |
| Spring Security / Authorization Server | 7.1.3 | Authorization Server is part of Spring Security 7; managed by Boot |
| MCP Java SDK | 2.1.0 | Same as the server side; `mcp-json-jackson3` is required at run time |
| Anthropic Java SDK | 3.17.0 | `com.anthropic:anthropic-java`, playground only |
| PostgreSQL | 17 | Compose and Testcontainers |

The Boot 4 starters used are `spring-boot-starter-security-oauth2-resource-server` and
`spring-boot-starter-security-oauth2-authorization-server`; the older `spring-boot-starter-oauth2-*` names are
deprecated in Boot 4.

**MCP protocol revision.** With an `initialize` request for `2025-11-25`, the server answers with protocol version
`2025-11-25` (checked with curl against the compose stack). The server runs stateless (no protocol sessions).

## Quick start

Needs Docker (with Compose). Builds both images, then starts PostgreSQL 17, the app and the auth server:

```bash
docker compose up --build
```

| URL | What |
|---|---|
| http://127.0.0.1:8080/api/v1/meta | Service name, version, commit |
| http://127.0.0.1:8080/v3/api-docs | OpenAPI document |
| http://127.0.0.1:8080/mcp | MCP endpoint (needs a bearer token) |
| http://127.0.0.1:9000/.well-known/oauth-authorization-server | Authorization server metadata |

Get a token with the local-only playground client and initialize an MCP session:

```bash
TOKEN=$(curl -s -u agentgate-playground:local-only-playground-secret-0001 \
  -d grant_type=client_credentials -d scope=tickets:read http://127.0.0.1:9000/oauth2/token | jq -r .access_token)

curl -s -X POST http://127.0.0.1:8080/mcp -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"curl","version":"0"}}}'
```

The ticket endpoints need a token for a user of a tenant (`sub`, `tenant_id`, `client_id` claims). The authorization
server issues such tokens from B3; until then the client-credentials token above gets 403 on `/api/v1/tickets`, and the
ticket API is exercised by the integration tests.

That client secret is a synthetic, local-only value; the `prod` profile requires `AGENTGATE_PLAYGROUND_CLIENT_SECRET`
(a `{bcrypt}` hash) and has no defaults. `scripts/fresh-clone-check.sh` runs all of the above and tears the stack down.

Use `127.0.0.1` rather than `localhost`: Compose publishes on IPv4 loopback, and `localhost` may resolve to `::1`,
where another local process could be listening.

## Development

Requires JDK 25 and Docker.

```bash
./mvnw spotless:apply && ./mvnw verify
```

`verify` runs unit tests (`*Test`), Testcontainers integration tests (`*IT`, PostgreSQL 17), the ArchUnit rules, a
context-loads smoke test for each application, the per-module JaCoCo gates, and regenerates `docs/openapi.json` (CI
fails if the committed copy is stale). With Colima, see the Docker notes in [AGENTS.md](AGENTS.md#7-commands).

## Security

Agents are untrusted callers; ticket text and comments are untrusted data. The rules are in
[AGENTS.md](AGENTS.md#2-agents-are-untrusted-callers). To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Licence

[Apache-2.0](LICENSE).

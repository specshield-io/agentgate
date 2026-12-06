# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Changed

- `AGENTGATE_PUBLIC_URL` (app and auth server) defines the two resources; tokens without the right audience are now
  rejected. Client-credentials token requests must send `resource`. The auth server's clients moved from
  `spring.security.oauth2.authorizationserver.client.*` to `agentgate.auth.*`.
- Dependabot: no major updates for REST Assured; CodeQL action updates grouped into one PR.

### Added

- MCP server (B4), [ADR 0005](docs/adr/0005-mcp-tool-surface.md):
  - Tools `search_tickets`, `get_ticket` (comments, status history, technicians for those who assign),
    `create_ticket` and `add_comment` (with `idempotency_key`), `assign_technician` (skill and region warnings) and
    `request_completion_approval` (pending human review; the ticket stays open). Strict input schemas
    (`additionalProperties: false`), output schemas, structuredContent and a text summary.
  - Resources `agentgate://schema/ticket` and `agentgate://policies/agent-rules`; prompt `triage_new_request`.
  - Every call: caller from the JWT as an AGENT, scope check, schema validation, then the REST API's application
    services. Errors are `isError` results `<kind>: <message>`.
  - `tool-manifest.lock` pins the tool names, descriptions and schemas (SHA-256).
  - Tests AG-M01 to AG-M08 and AG-M12 over Streamable HTTP with the MCP Java SDK client. An ArchUnit call-graph rule
    shows that no MCP code path reaches an approval decision.
- Core: `TicketService.history` (status changes from the audit trail), `technicians`/`technician`, and
  `AssignmentCheck` (skills inferred from the ticket text, region from the site address).
- Authentication and authorization (B3), [ADR 0004](docs/adr/0004-oauth-resources-and-mcp-client-registration.md):
  - Authorization server: authorization code + PKCE (S256) for the portal and MCP clients, client credentials for the
    playground; RFC 8707 resource indicators required (token `aud` = the requested resource, `invalid_target`
    otherwise); RS256 JWTs of 10 minutes signed with daily rotating keys; rotating refresh tokens ending 8 hours after
    sign-in; MCP client registration by Client ID Metadata Documents (SSRF-guarded fetch) and open Dynamic Client
    Registration; plain-English consent screen; demo login page with six personas (bcrypt).
  - Resource server: audience must equal `<public URL>/mcp` or `<public URL>/api` exactly (no passthrough); RS256 only;
    Protected Resource Metadata (RFC 9728); `WWW-Authenticate` with `resource_metadata` and `scope`; 403
    `insufficient_scope` names the scope; `Origin` allowlist on `/mcp`; CORS for browser MCP clients.
  - Tests AG-S01 to AG-S08, plus registration, refresh rotation, key rotation, SSRF guard and persona id contract tests.
- REST API (B2): ticket search with filters, PostgreSQL full-text search and paging (size clamped to 50); create,
  get, assign, start, request completion, cancel; comments; approvals (list, approve, reject: human supervisors only);
  audit trail search (supervisors); CSV export (staff and supervisors; RFC 4180, formula cells neutralised).
  `Idempotency-Key` on ticket and comment creation, scoped to the caller. Optional `version` on commands: a stale one is
  409. Problem types `invalid-state`, `stale-version`, `already-decided` and the idempotency types. `X-Correlation-Id`
  echoed and stored on audit events.
- Caller identity from the bearer token (`sub`, `tenant_id`, `client_id`); HUMAN only for configured first-party
  clients, role from the directory ([ADR 0003](docs/adr/0003-caller-identity-and-actor-type.md)). Scopes per endpoint.
- Flyway V3: full-text search column, `comments`, `idempotency_keys` (all with `tenant_id`).
- Tests AG-I01 (RBAC matrix, 70 cases) to AG-I07, plus real-token security tests in agentgate-app.
- Domain, tenancy and audit (B1): tenants, users (requester, staff, supervisor), technicians, tickets with per-tenant
  numbers (`FS-1001`), the ticket state machine, completion approvals that only a human supervisor can decide, and an
  audit event (with actor type and agent client id) for every change. Pure domain in `domain`, use cases in
  `TicketService` and `ApprovalService`.
- Flyway V2: `tenant_id` on every table, composite tenant foreign keys, optimistic locking, a database check that a
  decided approval has a human decider, and an append-only `audit_events` table (trigger; prod grants in
  [ADR 0002](docs/adr/0002-tenant-isolation-and-append-only-audit.md)). Tenant-scoped repositories only.
- Synthetic demo data seeded on startup when the database is empty: 2 tenants, 6 users, 8 technicians, 40 tickets in
  every status (`agentgate.demo.seed-on-startup`, `AGENTGATE_DEMO_SEED`).
- Tests AG-U01 to AG-U06, AG-P01 (jqwik) and AG-I00 (Testcontainers tenant isolation), plus ArchUnit rules that agent
  modules never reach `ApprovalService` and repositories never inherit unscoped CRUD.

- Repository bootstrap (B0): Maven modules `agentgate-core`, `agentgate-mcp`, `agentgate-playground`, `agentgate-app`
  and `auth-server`; Spring Boot 4.1.3, Spring AI 2.0.3, Spring Security 7.1.3 (Authorization Server), Java 25.
- `GET /api/v1/meta`, problem+json errors everywhere, deny-by-default security with bearer JWTs on `/api/**` and
  `/mcp`, a stateless Streamable HTTP MCP endpoint with no tools yet, and an authorization server with one
  client-credentials client.
- ArchUnit rules AG-A01 and AG-A02, a context-loads smoke test per application, `docs/openapi.json`.
- Docker images (one Dockerfile, two targets), Docker Compose (PostgreSQL 17, app, auth-server), CI, CodeQL, OpenSSF
  Scorecard and Dependabot.

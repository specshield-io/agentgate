# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Changed

- Dependabot: no major updates for REST Assured; CodeQL action updates grouped into one PR.

### Added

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

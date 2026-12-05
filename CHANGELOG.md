# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Changed

- Dependabot: no major updates for REST Assured; CodeQL action updates grouped into one PR.

### Added

- Repository bootstrap (B0): Maven modules `agentgate-core`, `agentgate-mcp`, `agentgate-playground`, `agentgate-app`
  and `auth-server`; Spring Boot 4.1.3, Spring AI 2.0.3, Spring Security 7.1.3 (Authorization Server), Java 25.
- `GET /api/v1/meta`, problem+json errors everywhere, deny-by-default security with bearer JWTs on `/api/**` and
  `/mcp`, a stateless Streamable HTTP MCP endpoint with no tools yet, and an authorization server with one
  client-credentials client.
- ArchUnit rules AG-A01 and AG-A02, a context-loads smoke test per application, `docs/openapi.json`.
- Docker images (one Dockerfile, two targets), Docker Compose (PostgreSQL 17, app, auth-server), CI, CodeQL, OpenSSF
  Scorecard and Dependabot.

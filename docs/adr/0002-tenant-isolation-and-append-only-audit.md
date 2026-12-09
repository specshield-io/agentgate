---
status: accepted
date: 2026-12-06
decision-makers: SpecShield Labs engineering
---

# ADR 0002: Tenant isolation in repositories and an append-only audit trail

## Context and Problem Statement

AgentGate holds the tickets of several field-service companies (tenants) in one database, and AI agents call it as
untrusted clients. A single missing `WHERE tenant_id = ?` would show one company's tickets to another. A single
`UPDATE` on the audit table would let a buggy or compromised caller rewrite who did what. How do we make both mistakes
hard to make, and visible in review and in tests?

## Decision Drivers

* A cross-tenant read must be impossible through the normal code path, not only through careful callers.
* Agent actions must be traceable after the fact, and the trace must not be editable by the application.
* The rules must be checked by tests, not only written down.
* Keep it simple enough for a demo: one schema, one PostgreSQL database.

## Considered Options

* Tenant id in every repository method, repositories without inherited CRUD, composite foreign keys (chosen)
* PostgreSQL row-level security (RLS) with a per-request `SET app.tenant_id`
* A schema or database per tenant

## Decision Outcome

Chosen option: **tenant id in every repository method**, backed by the database where it is cheap.

* Every table has `tenant_id` (V2 migration). Rows refer to each other through composite foreign keys
  `(tenant_id, id)`, so a ticket cannot point at another tenant's user or technician even through direct SQL.
* Spring Data repositories extend the bare `Repository` interface, so `findById`, `findAll` and `deleteAll` do not
  exist. Every query method starts `findByTenantId...` and takes the tenant id first. `RepositoryTenantScopeTest` and an
  ArchUnit rule check this; `TenantIsolationIT` (AG-I00) seeds two tenants and asserts that no query for one tenant
  returns a row of the other.
* Services take the tenant from the authenticated actor, never from the request body. A record of another tenant, a
  missing record and a record the caller may not see all answer "not found" (no enumeration).
* Ticket numbers are per tenant (`FS-1001`...), handed out by one atomic `INSERT ... ON CONFLICT DO UPDATE` on
  `ticket_counters`.
* Tickets and approvals use optimistic locking (`version`): saving a stale copy fails.
* Approvals carry a check constraint `approvals_decided_by_human`: a decided approval must have a `HUMAN` decider. The
  domain policy enforces the same rule; the constraint catches any code path that bypasses it.

**Audit trail.** `audit_events` is append-only, in two layers:

1. A trigger (`audit_events_no_update_or_delete`) refuses every `UPDATE` and `DELETE`, for every role, including the
   owner. The JPA entity is `@Immutable` and its repository has no update or delete method.
2. In production the application connects as a restricted role, and migrations run as a separate owner role
   (`spring.flyway.user`, from `AGENTGATE_DB_MIGRATION_USER` in the `prod` profile). The grants are code, not an
   operations step: the Flyway callback `db/migration/afterMigrate.sql` runs as the owner after every migration and
   grants to the group role `agentgate_runtime`, of which the application's login role is a member (both created by
   the database bootstrap):
   `SELECT, INSERT, UPDATE` on every table, `USAGE, SELECT` on sequences, **no** `UPDATE`, `DELETE` or `TRUNCATE` on
   `audit_events` and `agent_audit`, `DELETE` only on `idempotency_keys` (abandoned and expired keys), and nothing on
   `flyway_schema_history`. Demo resets run as the owner through `SECURITY DEFINER` functions (V5). Where the group
   does not exist (local Docker Compose, Testcontainers), one role owns everything and the callback does nothing; the
   triggers still apply. (A role setting naming the app role was tried first: RDS's master user, not a superuser, may
   not set custom parameters on a role.)

   `TwoDatabaseRolesIT` proves it with two real roles: the application starts, seeds, deletes idempotency keys and runs
   both demo resets as the restricted role, and gets `insufficient_privilege` (42501) for every update, delete or
   truncate of the audit tables. (An earlier version of this ADR listed the grants as SQL to run by hand. That set had
   no `DELETE` on `idempotency_keys`, which the application needs; the test would have caught it.)

The trigger does not fire on `TRUNCATE`. Only the owner may truncate (the app role has no grant). Integration tests
truncate between tests as the owner.

Audit rows hold status and assignment summaries only, never ticket titles, descriptions, notes or reasons: user-written
text is untrusted and may hold personal data.

### Consequences

* Good: the tenant filter is in the signature, so a missing filter fails to compile or fails a test, rather than
  leaking.
* Good: the audit trail cannot be edited by the application, even if the application is compromised.
* Bad: every new query needs a tenant-scoped method; there is no generic repository to fall back on.
* Good: the production grants live with the migrations and are tested with two roles; the login role's name can
  differ per environment, only the group's is fixed.

## Pros and Cons of the Options

### PostgreSQL row-level security

* Good: the database enforces the filter for every query, including ones written later.
* Bad: it depends on a session variable set on every pooled connection. A missed reset leaks between requests, and it is
  harder to see in a review. A possible later addition on top of the chosen option, not a replacement.

### A schema or database per tenant

* Good: the strongest isolation.
* Bad: migrations and connection pools multiply per tenant, which is far beyond the needs of a two-tenant demo.

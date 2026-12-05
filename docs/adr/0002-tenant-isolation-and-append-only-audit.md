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
2. In production the application connects as a role without `UPDATE`, `DELETE` or `TRUNCATE` on the table, and
   migrations run as a separate owner role (`spring.flyway.user`, from `AGENTGATE_DB_MIGRATION_USER` in the `prod`
   profile). The owner runs, after the first migration:

   ```sql
   -- agentgate_owner owns the schema and runs Flyway; agentgate_app is what the application logs in as.
   GRANT USAGE ON SCHEMA public TO agentgate_app;
   GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA public TO agentgate_app;
   GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO agentgate_app;
   REVOKE UPDATE, DELETE, TRUNCATE ON audit_events FROM agentgate_app;
   GRANT SELECT, INSERT ON audit_events TO agentgate_app;
   -- No DELETE on any table: the demo reset (B6) runs as the owner under a ShedLock lock.
   ALTER DEFAULT PRIVILEGES FOR ROLE agentgate_owner IN SCHEMA public
       GRANT SELECT, INSERT, UPDATE ON TABLES TO agentgate_app;
   ```

   Not done in local Docker Compose and Testcontainers, where one role owns everything; the trigger still applies there.
   This grant set is documented, not tested: no test runs with two roles yet.

The trigger does not fire on `TRUNCATE`. Only the owner may truncate (the app role has no grant). Integration tests
truncate between tests as the owner.

Audit rows hold status and assignment summaries only, never ticket titles, descriptions, notes or reasons: user-written
text is untrusted and may hold personal data.

### Consequences

* Good: the tenant filter is in the signature, so a missing filter fails to compile or fails a test, rather than
  leaking.
* Good: the audit trail cannot be edited by the application, even if the application is compromised.
* Bad: every new query needs a tenant-scoped method; there is no generic repository to fall back on.
* Bad: the production grants are an operations step outside the migrations, because role names differ per environment.

## Pros and Cons of the Options

### PostgreSQL row-level security

* Good: the database enforces the filter for every query, including ones written later.
* Bad: it depends on a session variable set on every pooled connection. A missed reset leaks between requests, and it is
  harder to see in a review. A possible later addition on top of the chosen option, not a replacement.

### A schema or database per tenant

* Good: the strongest isolation.
* Bad: migrations and connection pools multiply per tenant, which is far beyond the needs of a two-tenant demo.

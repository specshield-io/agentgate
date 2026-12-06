---
status: accepted
date: 2026-12-06
decision-makers: SpecShield Labs engineering
---

# ADR 0005: The MCP tool surface, and how a tool call is checked

## Context and Problem Statement

AgentGate's MCP server (Spring AI 2.0.3, MCP Java SDK 2.1.0, stateless Streamable HTTP at `/mcp`) gives AI agents six
tools, two resources and one prompt. Agents are untrusted callers (AGENTS.md, section 2). How does a tool call know who
is calling, which checks run in which order, how are errors reported, and how is the tool surface kept from changing
unnoticed?

## Decision Drivers

* The same rules as REST: tenant, role, ticket state and idempotency come from the application services, not from
  MCP code.
* The schema an agent sees in `tools/list` is exactly what is enforced.
* Agents can branch on errors; they never see stack traces or internals.
* No path from an agent to an approval decision, checked by a test rather than by convention.
* A change to what agents are told (names, descriptions, schemas) is visible in review.

## Decision Outcome

**Caller.** The SDK runs tool handlers on a Reactor thread, so there is no `SecurityContext` there. The app replaces
Spring AI's `WebMvcStatelessServerTransport` bean with one that has a context extractor. The extractor runs on the request
thread and resolves the caller from the validated JWT through the same `CallerSource` as REST. It also stores the
correlation id in the `McpTransportContext`. On `/mcp` every caller is an **AGENT**, whatever its OAuth client.

**Checks, in order** (`ToolExecutor`):

1. The token acts for a known user of a tenant (`forbidden` otherwise).
2. The token has the tool's scope (`insufficient_scope`): `tickets:read` for search and get, `tickets:write` for create,
   comment and request completion, and `tickets:assign` for assign.
3. The arguments match the tool's input schema (`validation`). Every input schema is strict:
   `additionalProperties: false`, required fields, enums, lengths and patterns. Validation uses networknt
   json-schema-validator 2020-12, and the messages name the field. The SDK's own input validation is switched off
   (`validateToolInputs(false)`) so that one validator, in one format, runs after the scope check.
4. For `create_ticket` and `add_comment`, the `idempotency_key` goes through `IdempotencyService`, scoped to the caller
   as in REST (ADR 0003). The request hash covers the tool name and the arguments other than the key. A completed call
   is replayed with `replayed: true`. Reusing a key with different arguments is a `conflict`.
5. The handler calls `TicketService` with the AGENT actor. Domain exceptions map to `validation`, `not_found`,
   `forbidden`, `invalid_state` and `conflict`. Anything else is logged with the correlation id and reported as
   `internal_error`.

**Errors** are tool results with `isError: true` and the text `<kind>: <message>`, with no structuredContent.
`rate_limited` and `disabled` are reserved for the guardrails (B5).

**Results** carry structuredContent that conforms to each tool's `outputSchema`, in snake_case, plus a short text
summary.

**No decisions.** No tool finishes, cancels or removes a ticket, or decides a completion request.
`request_completion_approval` creates a pending approval and returns `PENDING_HUMAN_APPROVAL` and a `review_url` in the
portal. Two checks enforce this. An ArchUnit rule follows the method call graph from every `agentgate-mcp` method
(including overrides of interface calls) and fails if it reaches `ApprovalService.approve` or `reject` (AG-M08). The
contract test fails if any tool name or description contains approve, close, delete, reject or decide.

**Pinning.** `ToolManifest` computes the SHA-256 of the canonical JSON of every tool's name, description, input schema
and output schema: sorted by name, keys sorted, nulls dropped. `tool-manifest.lock` holds the expected value.
`ToolManifestTest` (unit) and `McpContractIT` (over the wire, AG-M02) fail with instructions when they differ.

**Registration.** Tools, resources and prompts are explicit beans in `McpServerConfig`, not `@McpTool` annotations (the
annotation scanner is off). Spring AI collects beans of type `List<SyncToolSpecification>` (and likewise for resources
and prompts), not single specifications, so each kind is one list bean.

### Consequences

* Good: REST and MCP cannot drift in authorization; a policy change applies to both.
* Good: agents get the same strict schema they are shown, and errors they can act on.
* Good: a tool change without a lock change fails the build, and the lock diff shows reviewers that what agents are
  told has changed.
* Bad: the transport bean replaces Spring AI's default, so a Spring AI upgrade that changes how that bean is built
  needs a look here. The contract test (AG-M01) catches a broken transport.
* Neutral: `get_ticket` lists the tenant's technicians only for callers who may assign work (staff, supervisors).

### Confirmation

`McpContractIT` (AG-M01 to AG-M08, AG-M12; MCP Java SDK client over Streamable HTTP with test-issued JWTs), `McpToolsIT`
(every tool and error kind against PostgreSQL), `ToolManifestTest`, `ArgumentValidatorTest` and
`ArchitectureTest.noCallPathFromMcpToApprovalDecisions`.

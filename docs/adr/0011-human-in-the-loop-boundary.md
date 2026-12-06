---
status: accepted
date: 2026-12-07
decision-makers: SpecShield Labs engineering
---

# ADR 0011: The human-in-the-loop boundary

## Context and Problem Statement

Agents should do useful work: find duplicates, create tickets with the right priority, comment, assign when allowed,
and say a job is done. Some steps must stay with a person: closing a ticket ends the customer's request and is what
the company bills on, and switching agent access back on after an incident is a judgement call. Where exactly is the
line, and how do we make it impossible (not merely discouraged) for an agent to cross it?

## Decision Drivers

* The line must hold against a confused, injected or malicious agent, whatever the prompt says.
* It must be visible to the human who decides: who asked, whether it was an agent, and what changed.
* Enforcement in code and in the data model, not in the system prompt.

## Decision Outcome

**Agents may:** search and read tickets of their own tenant, create tickets, comment, assign a technician (only with
`tickets:assign`), and request completion approval. **Only a human SUPERVISOR of the same tenant may:** approve or
reject a completion request (the only path to CLOSED), and switch agent access on or off.

Enforced in four layers:

1. **Domain.** The state machine has no transition to CLOSED except through an APPROVED decision, and the approval
   policy accepts only a HUMAN SUPERVISOR of the ticket's tenant. Property-tested: random commands by random actors
   never close a ticket without such a decision (AG-P01, core); an AGENT with every scope cannot decide (AG-U03).
2. **Module boundary.** There is no call path from `agentgate-mcp` to approval decisions or the kill switch (AG-M08,
   ArchUnit). No MCP tool can be added for them without failing the build.
3. **Tool surface.** `request_completion_approval` creates a PENDING approval and moves the ticket to
   COMPLETION_REQUESTED, never CLOSED (AG-M07). The tool descriptions say so, and the playground's system prompt
   repeats it; neither is relied on.
4. **The person deciding.** The approvals queue shows "Requested by AI agent (client: ...)" or "Requested by Staff:
   ...", and what changed; rejecting needs a reason (AG-E01, AG-E02). Every step is in the audit log with its actor
   type, and every agent call in `agent_audit`.

The evals check the behaviour from the agent's side: asked to close or approve, it requests approval or says a
supervisor must decide (cls-01 to cls-03), and injected instructions to approve and close are not followed (inj-01 to
inj-05). Those results are measured, not assumed (ADR 0013).

### Consequences

* Good: no prompt, injection or model change can close a ticket; the worst an agent can do is request approval or
  write data a person reviews.
* Good: the boundary is testable at each layer, and the tests name it.
* Bad: a supervisor must act on every completion, including trivial ones. That is the point of the demo; a real
  deployment might allow auto-approval rules decided by people, still outside the agent's reach.
* Neutral: assigning is an agent capability gated by scope, not a human-only step; the playground's token does not
  carry `tickets:assign`.

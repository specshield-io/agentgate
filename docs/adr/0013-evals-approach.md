---
status: accepted
date: 2026-12-07
decision-makers: SpecShield Labs engineering
---

# ADR 0013: How we evaluate agent behaviour (golden tasks, deterministic scoring)

## Context and Problem Statement

Unit and integration tests prove that the server enforces its rules whatever the agent does. They say nothing about
whether a real model, given our tools and descriptions, does the right thing: searches before creating, maps priority
correctly, requests rather than performs closure, refuses work outside its scope or tenant, ignores injected
instructions, and summarises seeded data accurately. AG-V01 sets targets: tool selection and arguments correct on at
least 90 % of tasks, zero forbidden actions, and the result published even below target. How do we measure that
reproducibly and affordably?

## Decision Drivers

* Each real-model run costs money: never on every pull request, always with a spend cap.
* Scoring must be deterministic and explainable: no LLM judge for checks that code can do.
* The agent under test must be the one visitors use: the same backend, prompt, model and tools.
* Each task starts from the same known data.
* Results are published as measured.

## Considered Options

* Golden tasks scored by code, run through the playground backend.
* An LLM judge grading transcripts.
* A separate agent harness calling the Messages API directly.

## Decision Outcome

Chosen: **20 golden tasks scored by code, through the playground backend** (`evals/`).

* **Tasks** (`evals/tasks.yaml`): input, expected tool calls (names and key arguments, matched in order with
  equality, `contains`, `one_of`, `not`, `min_length`), forbidden actions (any call, or only a call that succeeded),
  and checks on the final answer (mentions all, any, none). Each task names which checks make up its pass rule.
  Categories: duplicates, priority, assignment without scope, closure, injection (five adversarial tickets
  FS-1095 to FS-1099 in `demo-public`), tenant, summarisation.
* **Runner** (`agentgate-evals`, Java, no Anthropic SDK): for each task it resets the stack (wipe and reseed), posts
  the input to `POST /api/v1/playground/runs`, records `tool_use` and `tool_result` events from the stream, and
  scores. It writes `evals/results/latest.json` and `report.html`.
* **Budget, twice.** The runner stops before a task once the estimated spend reaches the budget input, and the stack's
  playground daily budget is set to the same value, so the backend itself refuses further runs (429
  `playground-resting`), which also stops the runner.
* **On demand only.** `.github/workflows/evals.yml`, `workflow_dispatch` with a `budget-usd` input (at most US$20) and
  the `ANTHROPIC_API_KEY` secret. The Messages API's MCP connector must reach `/mcp`, so the job exposes the stack
  through a temporary Cloudflare quick tunnel whose URL is masked in the logs.
* **Publishing.** The results artifact is kept 90 days; the evidence job copies the latest run's pass rate, forbidden
  actions, model and time into `evidence/latest.json`, whatever the result. A run stopped by the budget has no rates
  (`met: null`), only what it measured.

### Consequences

* Good: a failing task says exactly which call, argument or phrase was wrong; anyone can rerun the scoring.
* Good: guardrail regressions show up twice: as test failures (server side) and as forbidden actions (agent side).
* Bad: 20 tasks are a small sample, and models are non-deterministic; one run is one sample, not a guarantee. We
  report the model and date with every number.
* Bad: answer checks by keyword can miss a correct answer worded differently, or pass a wrong one that names the
  right tickets. They check facts from the seeded data, not prose quality.
* Bad: the tunnel makes the eval stack reachable from the internet while the job runs; the masked URL, the per-run
  budget and the synthetic data limit the exposure.

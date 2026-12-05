# Contributing to AgentGate

Thanks for helping. AgentGate is a SpecShield Labs internal demonstration: **synthetic data only**, never real customer
or personal data, including in tests, fixtures, logs, screenshots, prompts, evals and issues.

## Before you start

Read [AGENTS.md](AGENTS.md). It holds the agent rules, the architecture rules, the testing rules and the Definition of
Done, and it applies equally to people and AI agents. For a significant design change, write an ADR in `docs/adr/`
([ADR 0001](docs/adr/0001-record-architecture-decisions.md) explains how).

## Workflow

1. Branch from `main`. Keep a pull request to one change.
2. Every behaviour change ships with tests. Use a catalogue ID (`AG-XXX`) in the test name when one exists for the
   behaviour; do not invent IDs.
3. Run the checks CI runs:

   ```bash
   ./mvnw spotless:apply && ./mvnw verify   # format, unit + integration tests, coverage gates
   ```

4. If the API changed, commit the regenerated `docs/openapi.json`. A backward-incompatible change needs a new API
   version.
5. Update the README where behaviour changed, and add a line under `[Unreleased]` in [CHANGELOG.md](CHANGELOG.md).
6. Open the pull request. Explain *why*, and say why for any new dependency. CI must be green, and a maintainer listed
   in [CODEOWNERS](.github/CODEOWNERS) reviews it.

## Honesty rule

Any number you write (latency, coverage, eval scores, token spend) must come from a run anyone can reproduce from this
repository, and you must say how it was measured. If it was not measured, do not write it.

## Security

Do not open a public issue for a vulnerability; follow [SECURITY.md](SECURITY.md).

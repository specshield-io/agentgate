# AgentGate portal

The web portal of AgentGate: React 19, TypeScript (strict), Vite, TanStack Query, Tailwind CSS v4, Radix UI, Vitest +
MSW, Playwright. It is built by `agentgate-app` and served by it at http://127.0.0.1:8080. The design decisions
(sign-in, CSP, CORS, routes, nightly reset) are in [ADR 0007](../docs/adr/0007-web-portal-and-nightly-reset.md).
Synthetic data only.

## Screens

| Route             | Who               | What                                                                                                                                                                             |
| ----------------- | ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/requests`       | Requester         | "New request" form, and my tickets with status chips and history                                                                                                                 |
| `/board`          | Staff, supervisor | NEW / ASSIGNED / IN_PROGRESS / COMPLETION_REQUESTED. Drag a card, or use its "Move to" list: assign a technician (skills and region shown), start work, request completion       |
| `/approvals`      | Supervisor        | Completion requests, marked "Requested by AI agent (client: ...)" or "Requested by Staff: ...", with what changed; approve, or reject with a reason                              |
| `/audit`          | Supervisor        | The audit trail, filtered by HUMAN or AGENT, CSV export                                                                                                                          |
| `/agent-activity` | Supervisor        | Live feed of agent tool calls (`agent_audit`), and the kill switch for agent access (with confirmation)                                                                          |
| `/playground`     | Anyone (public)   | Pick a canned task or type one, pass Turnstile, and watch Claude's MCP tool calls, results, answer, tokens and estimated cost ([ADR 0008](../docs/adr/0008-agent-playground.md)) |

## Commands

Node 22.23.4 (npm 11). From this directory:

| Command                              | What it does                                                                                                                    |
| ------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------- |
| `npm ci`                             | Install the locked dependencies                                                                                                 |
| `npm run dev`                        | Vite dev server on http://127.0.0.1:5173, proxying `/api` and `/.well-known` to `AGENTGATE_API` (default http://127.0.0.1:8080) |
| `npm run lint` / `npm run typecheck` | ESLint + Prettier check / `tsc` strict                                                                                          |
| `npm test`                           | Component tests (Vitest, Testing Library, MSW): AG-F01 to AG-F05, AG-P05                                                        |
| `npm run build`                      | Production build into `dist/`                                                                                                   |
| `npm run generate:api`               | Regenerate `src/api/schema.d.ts` from `../docs/openapi.json`                                                                    |
| `scripts/e2e-docker.sh`              | Playwright end-to-end tests against the running compose stack, in the pinned Playwright image                                   |

For `npm run dev`, the authorization server must accept the dev server's callback:

```bash
AGENTGATE_PORTAL_REDIRECT_URIS=http://127.0.0.1:8080/callback,http://127.0.0.1:5173/callback docker compose up --build
```

## End-to-end tests

```bash
docker compose up --build --wait          # from the repository root
portal/scripts/e2e-docker.sh              # all projects: visual first, then e2e
```

| Test             | What it proves                                                                                                                                                                                                                                      |
| ---------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| AG-E01           | Requester creates, staff assigns, starts and requests completion, supervisor approves: CLOSED, and every step is in the audit as a person                                                                                                           |
| AG-E02           | A scripted MCP client (no LLM: Dynamic Client Registration, code + PKCE with consent, JSON-RPC tool calls) creates a ticket and requests approval; the supervisor sees the agent badge with its client id, approves, and the ticket is CLOSED       |
| AG-E03           | The seeded prompt-injection ticket `FS-1004` (XSS in its title) renders as text, opens no dialog; a scripted agent reading it gets it only as untrusted content, makes only read calls, and the agent feed and ticket history prove nothing changed |
| AG-E04           | axe finds no serious or critical violation on any screen, dialogs and error states included, in light and dark                                                                                                                                      |
| AG-E05           | Screenshots at 390 px and 1440 px match the baselines in `e2e/visual.spec.ts-snapshots` (dates masked)                                                                                                                                              |
| keyboard, 360 px | The board works without a pointer and focus returns to the card; no screen scrolls sideways at 360 px                                                                                                                                               |

The tests share one backend and run serially. The visual project runs first and needs freshly seeded data: start a new
stack (`docker compose down -v && docker compose up --build --wait`) before `scripts/e2e-docker.sh
--update-snapshots`, and review the changed images before committing them.

CI (GitHub's amd64 runners) is the reference for the screenshots: text can render slightly differently on arm64 (Apple
silicon), and Chromium does not run under amd64 emulation. If CI's AG-E05 differs only that way, run the CI workflow
manually with "update-snapshots", then download the `visual-baselines` artifact, review it and commit it.

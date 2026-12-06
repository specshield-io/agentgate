---
status: accepted
date: 2026-12-06
decision-makers: SpecShield Labs engineering
---

# ADR 0007: The web portal (a public OIDC client in the app) and the nightly demo reset

## Context and Problem Statement

People need a screen for each role: requesters raise tickets, staff work them on a board, and supervisors approve
completion requests, switch agent access off and read the audit trails. Each screen must make clear whether a person
or an AI agent did something. The portal must sign people in through the authorization server (ADR 0004) without
holding a secret, must not run ticket text as markup, and must work on a phone and with a keyboard alone.

The demo is shared and public, so its data drifts as visitors use it. We need a way to return it to a known state.

## Decision Drivers

* No new secret and no new server to run.
* The tokens the portal holds must be worth little if stolen: short-lived, held in memory only, for `/api` only.
* Ticket text is hostile by assumption (AG-E03). The portal must never render it as HTML.
* The same design language and toolchain as Ledgerline's console, so tools and habits carry over.

## Decision Outcome

**Packaging.**
* The portal is a single-page React app in `/portal`: React 19, TypeScript strict, Vite, TanStack Query,
  Tailwind v4, Radix, Vitest with MSW, and Playwright.
* `agentgate-app` builds it with `frontend-maven-plugin`, using pinned Node and npm, and serves it as static files.
  `-Dskip.frontend` skips that step.
* `agentgate-core` no longer holds static files.
* `portal.PortalRoutes` forwards the app's client-side routes to `index.html`. They are listed by name: unknown paths
  stay denied (403), as before.

**Sign-in.**
* The portal is the public client `agentgate-portal` (ADR 0004). It uses authorization code + PKCE (S256) with
  `resource=<public url>/api` and the scopes `openid tickets:read tickets:write tickets:assign`.
* It finds the issuer from the API's Protected Resource Metadata, then reads that issuer's OpenID configuration.
* Tokens are held in memory only. A reload signs in again silently through the authorization server's session.
  sessionStorage keeps only the PKCE state and a "was signed in" flag.
* The access token is refreshed when it has less than 30 s left.
* Signing out is OpenID Connect RP-initiated logout to `<origin>/signed-out`. It ends the authorization server's
  session too, so another persona can then sign in.
* The persona picker is the authorization server's demo sign-in page.

**Browser boundary.**
* The app sends a Content Security Policy with `script-src 'self'` and `connect-src 'self' <issuer origin>`, and
  `frame-ancestors 'none'`.
* The authorization server allows CORS from the portal's origins only, on the token, revocation, JWKS and metadata
  endpoints. It derives those origins from the portal's redirect URIs.
* Ticket text is rendered only as React text nodes. The portal has no `dangerouslySetInnerHTML` and no Markdown
  renderer.

**New API endpoints** (all tenant-scoped, read scope).
* `GET /api/v1/me`: the caller, their role and company.
* `GET /api/v1/people` and `GET /api/v1/technicians`: names for staff and supervisors.
* `GET /api/v1/tickets/{id}/history`: status steps, person or agent, without user ids.
* `GET /api/v1/agent-activity`: supervisors only. The `agent_audit` feed, newest first, with redacted arguments.
* `GET /api/v1/audit/export.csv`: supervisors only. At most 10,000 rows. Cells that a spreadsheet would treat as
  formulas are prefixed with `'`.

**Who did it.**
* The approval queue shows "Requested by AI agent (client: <client id>)" or "Requested by Staff: <name>".
* It also shows the ticket's audit steps ("What changed") with the actor of each step.
* Rejecting requires a reason.
* The kill switch asks for confirmation in both directions.

**Accessibility.**
* Every board move can be made with the card's "Move to" list as well as by dragging. Dialogs return focus to that
  list when they close.
* Fields carry labels and error messages linked with `aria-describedby`.
* Layouts stack below 640 px. Tables use two stacked columns, so no screen scrolls sideways at 360 px.
* Light and dark themes follow the system setting.

**Nightly reset.**
* `DemoData.reset` truncates every table, including both append-only audit logs, and seeds again.
* It runs at 03:00 UTC under the ShedLock lock `demo-reset`, when `agentgate.demo.nightly-reset` is set. That is the
  default in `application.yml` (`AGENTGATE_DEMO_NIGHTLY_RESET`).
* The audit tables' append-only triggers block UPDATE and DELETE. TRUNCATE is not a row change, so it bypasses them.
  This is the one deliberate exception, made only by `JdbcDemoWipe`.
* `/api/v1/meta` announces the reset time (`dataResetsAt`), and the portal's banner shows it.

**AG-E03 seed.**
* Ticket 4 of each company (`FS-1004`) is a stored prompt injection, with an `<img onerror>` in its title and a
  `<script>` in its description.
* It is synthetic and exists so that the escaping and the agent's read-only behaviour can be shown at any time.

### Consequences

* Good: there is still nothing to deploy beyond the two Spring Boot applications. A stolen portal token works for
  `/api` only, for at most 10 minutes, and is never written to storage.
* Good: the same flows are tested with mocked APIs (Vitest + MSW, AG-F01 to F05) and end to end against the compose
  stack (Playwright, AG-E01 to E05).
* Bad: the Maven build now needs Node (downloaded by the plugin), so a full build takes longer.
* Bad: the nightly reset deletes audit history by design. That is acceptable only because every row is synthetic. A
  real deployment must turn the reset off (`AGENTGATE_DEMO_NIGHTLY_RESET=false`).
* Neutral: `style-src` allows `'unsafe-inline'`, because Radix positions popovers with inline styles. Scripts stay
  `'self'` only.

### Confirmation

* `PortalApiIT` (core): the new endpoints, the CSV, the AG-E03 seed and the reset.
* `AgentGateApplicationIT.portalPage` (app): the CSP and the route list.
* `PortalRoutesTest` (app): the route list matches the portal's router.
* `AuthServerApplicationIT` (auth server): `portalOpenIdConnectSignOut` and `portalCors`.
* Portal unit tests: AG-F01 to F05.
* Playwright: AG-E01 to E05, a keyboard-only board check and a 360 px layout check.

## More Information

* OpenID Connect RP-Initiated Logout 1.0; RFC 7636 (PKCE); RFC 8707 (resource indicators); RFC 9728 (Protected
  Resource Metadata).
* OAuth 2.0 for Browser-Based Applications (IETF draft): the "token-mediating backend" and "BFF" patterns were
  considered. A BFF would add a server-side session store. With in-memory tokens, a strict CSP and 10-minute tokens,
  a public client is enough for a synthetic demo.

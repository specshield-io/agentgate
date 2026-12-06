// AG-N01: MCP tools/call at 50 requests/s, p95 under 250 ms, excluding any LLM: k6 is the MCP client. Each request is
// a stateless Streamable HTTP tools/call (search_tickets or get_ticket) with a real bearer token from the
// authorization server, so the whole guard sequence runs: token, kill switch, rate limit, scope, schema, service,
// output hygiene, agent audit row. Synthetic data only. Run through perf/run.sh.
import exec from "k6/execution";
import encoding from "k6/encoding";
import http from "k6/http";
import { check, fail } from "k6";

const APP = __ENV.APP_URL || "http://app:8080";
const AUTH = __ENV.AUTH_URL || "http://auth-server:9000";
// The MCP resource (token audience): AGENTGATE_PUBLIC_URL + /mcp, as the app is configured.
const RESOURCE = __ENV.MCP_RESOURCE || "http://127.0.0.1:8080/mcp";
// The local-only playground client (README); not a secret.
const CLIENT = __ENV.CLIENT_ID || "agentgate-playground";
const SECRET = __ENV.CLIENT_SECRET || "local-only-playground-secret-0001";
const RATE = Number(__ENV.RATE || 50);
const RAMP = __ENV.RAMP || "15s";
const HOLD = __ENV.HOLD || "2m";
const OUTPUT = __ENV.SUMMARY_FILE || "/perf/results/summary.json";

export const options = {
  scenarios: {
    tools_call: {
      executor: "ramping-arrival-rate",
      startRate: 5,
      timeUnit: "1s",
      preAllocatedVUs: 50,
      maxVUs: 200,
      stages: [
        { target: RATE, duration: RAMP },
        { target: RATE, duration: HOLD },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<250"],
    checks: ["rate>0.99"],
  },
  summaryTrendStats: ["avg", "min", "med", "max", "p(90)", "p(95)", "p(99)"],
};

// One 10-minute token for the run (the test lasts about 2.5 minutes), acting as the demo-public staff operator.
export function setup() {
  const res = http.post(
    `${AUTH}/oauth2/token`,
    { grant_type: "client_credentials", scope: "tickets:read", resource: RESOURCE },
    { headers: { Authorization: `Basic ${encoding.b64encode(`${CLIENT}:${SECRET}`)}` }, tags: { name: "token" } },
  );
  if (res.status !== 200) fail(`token request failed: HTTP ${res.status}`);
  return { token: res.json("access_token") };
}

const TICKETS = Array.from({ length: 12 }, (_, i) => `FS-${1001 + i}`);
const QUERIES = ["leak", "heat", "noise", "water", "fan", "breaker"];

export default function (data) {
  const n = exec.scenario.iterationInTest;
  const call =
    n % 2 === 0
      ? { name: "search_tickets", arguments: { query: QUERIES[n % QUERIES.length], limit: 10 } }
      : { name: "get_ticket", arguments: { ticket_number: TICKETS[n % TICKETS.length] } };
  const res = http.post(
    `${APP}/mcp`,
    JSON.stringify({ jsonrpc: "2.0", id: n, method: "tools/call", params: call }),
    {
      headers: {
        Authorization: `Bearer ${data.token}`,
        "Content-Type": "application/json",
        Accept: "application/json, text/event-stream",
        "MCP-Protocol-Version": "2025-11-25",
      },
      tags: { name: "tools/call", tool: call.name },
    },
  );
  check(res, {
    "HTTP 200": (r) => r.status === 200,
    "tool succeeded": (r) => r.status === 200 && r.body.includes('"isError":false'),
  });
}

export function handleSummary(data) {
  const m = data.metrics;
  const value = (name, stat) => (m[name] && m[name].values ? m[name].values[stat] : null);
  const text = [
    "AG-N01 MCP tools/call",
    `requests  ${value("http_reqs", "count")} (${value("http_reqs", "rate")?.toFixed(1)}/s, including 1 token request)`,
    `p95       ${value("http_req_duration", "p(95)")?.toFixed(1)} ms (threshold < 250 ms)`,
    `failed    ${(100 * (value("http_req_failed", "rate") ?? 0)).toFixed(3)} % (threshold < 1 %)`,
    `checks    ${(100 * (value("checks", "rate") ?? 0)).toFixed(3)} % passed (threshold > 99 %)`,
    "",
  ].join("\n");
  return { [OUTPUT]: JSON.stringify(data, null, 2), stdout: text };
}

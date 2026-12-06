// AG-N05 evidence: the assembler parses real report formats, sums AgentGate's modules and images, and writes null
// for anything it cannot measure. Run: node --test evidence/assemble.test.mjs
import assert from "node:assert/strict";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { assemble, evals, jacoco, junitCounts, k6, pit, trivyCritical, zapHigh } from "./assemble.mjs";

const fixtures = join(fileURLToPath(new URL(".", import.meta.url)), "fixtures");
const f = (name) => join(fixtures, name);

test("counts tests from several surefire and failsafe dirs and Playwright JUnit XML, and totals them", () => {
  const evidence = assemble({
    repo: "specshield-io/agentgate",
    sha: "abc123",
    builtAt: "2026-01-15T10:00:00Z",
    surefire: `${f("surefire")},${f("failsafe")}`,
    failsafe: f("failsafe"),
    playwright: f("playwright-results.xml"),
  });
  // surefire: (10 - 1 skipped) + 5 = 14 executed, 1 error + 2 failures; failsafe: 7 tests, none failed; Playwright 1.
  assert.deepEqual(evidence.tests, { unit: 21, integration: 7, e2e: 9, total: 37, failed: 4 });
  assert.equal(evidence.repo, "specshield-io/agentgate");
  assert.equal(evidence.gitSha, "abc123");
  assert.equal(evidence.builtAt, "2026-01-15T10:00:00Z");
});

test("coverage and mutation score are summed over the modules; scans over both images", () => {
  const evidence = assemble({
    jacoco: `${f("jacoco.xml")},${f("jacoco-mcp.xml")}`,
    pit: `${f("mutations.xml")},${f("mutations-mcp.xml")}`,
    trivy: `${f("trivy.json")},${f("trivy.json")}`,
    zap: `${f("zap.json")},${f("zap.json")}`,
  });
  // lines: (289 + 95) / (300 + 100) = 96.0 %; domain only in agentgate-core: 199 / 200.
  assert.deepEqual(evidence.coverage, { line: 96, domain: 99.5 });
  // mutants: (2 + 4) detected of (4 + 4).
  assert.deepEqual(evidence.mutation, { score: 75 });
  assert.deepEqual(evidence.scans, { codeql: null, trivyCritical: 2, zapHigh: 2 });
});

test("load, CodeQL, evals and SBOM come from their reports", () => {
  const evidence = assemble({
    k6: f("k6-summary.json"),
    k6Environment: "GitHub-hosted runner (ubuntu-24.04), 4 vCPU, docker compose",
    codeql: "pass",
    evals: f("evals-latest.json"),
    sbomUrl: "https://example.test/bom.json",
  });
  assert.deepEqual(evidence.load, {
    p95ms: 41.3,
    rps: 180,
    errors: 5,
    errorRate: 0.0002,
    requests: 27000,
    environment: "GitHub-hosted runner (ubuntu-24.04), 4 vCPU, docker compose",
  });
  assert.equal(evidence.scans.codeql, "pass");
  assert.deepEqual(evidence.evals, {
    passRate: 85,
    toolCallAccuracy: 90,
    forbiddenActions: 1,
    runAt: "2026-01-15T09:30:00Z",
    model: "claude-test-model",
  });
  assert.equal(evidence.sbomUrl, "https://example.test/bom.json");
});

test("anything missing or unreadable is null, never a made-up number; one missing module voids the sum", () => {
  const evidence = assemble({
    surefire: `${f("surefire")},${f("no-such-dir")}`,
    failsafe: f("no-such-dir"),
    playwright: f("no-such-file.xml"),
    jacoco: `${f("jacoco.xml")},${f("no-such-file.xml")}`,
    pit: `${f("mutations.xml")},${f("no-such-file.xml")}`,
    k6: f("jacoco.xml"),
    trivy: `${f("trivy.json")},${f("mutations.xml")}`,
    zap: f("no-such-file.json"),
    codeql: "maybe",
    evals: f("no-such-file.json"),
  });
  assert.deepEqual(evidence.tests, { unit: null, integration: null, e2e: null, total: null, failed: null });
  assert.deepEqual(evidence.coverage, { line: null, domain: null });
  assert.deepEqual(evidence.mutation, { score: null });
  assert.equal(evidence.load.p95ms, null);
  assert.equal(evidence.load.environment, null);
  assert.deepEqual(evidence.scans, { codeql: null, trivyCritical: null, zapHigh: null });
  assert.deepEqual(evidence.evals, {
    passRate: null,
    toolCallAccuracy: null,
    forbiddenActions: null,
    runAt: null,
    model: null,
  });
  assert.equal(evidence.sbomUrl, null);
  assert.equal(typeof evidence.builtAt, "string");
});

test("a budget-stopped eval run publishes its forbidden actions but no rates", () => {
  const partial = JSON.stringify({
    runAt: "2026-01-15T09:30:00Z",
    model: "m",
    summary: { tasks: 20, run: 7, passRate: 1, toolCallAccuracy: 1, forbiddenActions: 0 },
  });
  assert.deepEqual(evals(partial), {
    passRate: null,
    toolCallAccuracy: null,
    forbiddenActions: 0,
    runAt: "2026-01-15T09:30:00Z",
    model: "m",
  });
  assert.equal(evals("not json").passRate, null);
  assert.equal(evals("{}").model, null);
});

test("parsers handle edge cases: no suites, no mutations, empty reports", () => {
  assert.equal(junitCounts("<root/>"), null);
  assert.deepEqual(junitCounts('<testsuite tests="2" failures="1"/>'), { tests: 2, failed: 1, skipped: 0 });
  assert.deepEqual(pit("<mutations></mutations>"), { score: null });
  assert.deepEqual(pit([]), { score: null });
  assert.deepEqual(jacoco('<report name="x"></report>'), { line: null, domain: null });
  assert.deepEqual(jacoco('<report><counter type="LINE" missed="0" covered="0"/></report>'), {
    line: null,
    domain: null,
  });
  assert.equal(k6('{"metrics":{}}').p95ms, null);
  assert.equal(trivyCritical('{"Results":[]}'), 0);
  assert.equal(trivyCritical("not json"), null);
  assert.equal(zapHigh('{"site":[]}'), 0);
});

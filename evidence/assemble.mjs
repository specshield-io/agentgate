#!/usr/bin/env node
// Assembles evidence/latest.json from the reports a CI run produced. Every number is parsed from a report; a report
// that is missing or unreadable gives null ("not measured"), never a default value. No dependencies: Node 22+.
// AgentGate has several Maven modules and two images, so the report options take comma-separated lists: every listed
// report must be readable, or the figure is null (a partial sum would understate the totals).
//
// node evidence/assemble.mjs --out latest.json --repo owner/name --sha <sha> \
//   [--surefire dir,dir] [--failsafe dir,dir] [--playwright junit.xml] [--jacoco xml,xml] [--pit xml,xml] \
//   [--k6 summary.json] [--k6-environment "..."] [--trivy json,json] [--zap json,json] \
//   [--codeql pass|fail] [--evals latest.json] [--sbom-url url] [--source-urls json]
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

function read(path) {
  if (!path) return null;
  try {
    return readFileSync(path, "utf8");
  } catch {
    return null;
  }
}

function attributes(tag) {
  const attrs = {};
  for (const m of tag.matchAll(/([\w:-]+)\s*=\s*(["'])(.*?)\2/g)) attrs[m[1]] = m[3];
  return attrs;
}

function int(value) {
  const n = Number.parseInt(value ?? "", 10);
  return Number.isFinite(n) ? n : null;
}

function round(value, digits = 1) {
  if (value === null || !Number.isFinite(value)) return null;
  const f = 10 ** digits;
  return Math.round(value * f) / f;
}

/** Counts from one JUnit XML document: the root <testsuites> totals, or the sum of its <testsuite> elements. */
export function junitCounts(xml) {
  if (!xml) return null;
  const root = xml.match(/<testsuites\b[^>]*>/);
  if (root) {
    const a = attributes(root[0]);
    if (a.tests !== undefined) {
      return { tests: int(a.tests), failed: (int(a.failures) ?? 0) + (int(a.errors) ?? 0), skipped: int(a.skipped) ?? 0 };
    }
  }
  const suites = [...xml.matchAll(/<testsuite\b[^>]*>/g)].map((m) => attributes(m[0]));
  if (suites.length === 0) return null;
  return suites.reduce(
    (sum, a) => ({
      tests: sum.tests + (int(a.tests) ?? 0),
      failed: sum.failed + (int(a.failures) ?? 0) + (int(a.errors) ?? 0),
      skipped: sum.skipped + (int(a.skipped) ?? 0),
    }),
    { tests: 0, failed: 0, skipped: 0 },
  );
}

function list(value) {
  if (!value) return [];
  return String(value)
    .split(",")
    .map((p) => p.trim())
    .filter(Boolean);
}

/** Sums one figure over several reports; null if there are none or any of them gives null. */
function sumAll(values) {
  if (values.length === 0 || values.some((v) => v === null)) return null;
  return values.reduce((a, b) => a + b, 0);
}

/** Surefire/failsafe write one TEST-*.xml per class; executed tests exclude skipped ones. Several dirs: summed. */
export function junitDirs(dirs) {
  const counts = list(dirs).map(junitDir);
  if (counts.length === 0 || counts.some((c) => c === null)) return null;
  return { tests: sumAll(counts.map((c) => c.tests)), failed: sumAll(counts.map((c) => c.failed)) };
}

export function junitDir(dir) {
  if (!dir) return null;
  let files;
  try {
    files = readdirSync(dir).filter((f) => /^TEST-.*\.xml$/.test(f));
  } catch {
    return null;
  }
  if (files.length === 0) return null;
  let tests = 0;
  let failed = 0;
  let skipped = 0;
  for (const f of files) {
    const c = junitCounts(read(join(dir, f)));
    if (!c) return null;
    tests += c.tests;
    failed += c.failed;
    skipped += c.skipped;
  }
  return { tests: tests - skipped, failed };
}

export function playwright(path) {
  const c = junitCounts(read(path));
  return c ? { tests: c.tests - c.skipped, failed: c.failed } : null;
}

function lineCounts(fragment) {
  // A JaCoCo element's own counters come after its children, so the last LINE counter belongs to the element.
  const counters = [...fragment.matchAll(/<counter\b[^>]*type="LINE"[^>]*\/>/g)];
  if (counters.length === 0) return null;
  const a = attributes(counters.at(-1)[0]);
  const covered = int(a.covered);
  const missed = int(a.missed);
  if (covered === null || missed === null || covered + missed === 0) return null;
  return { covered, missed };
}

function percent(counts) {
  return counts ? round((100 * counts.covered) / (counts.covered + counts.missed)) : null;
}

function jacocoCounts(xml, domainPackage) {
  if (!xml || !xml.includes("<report")) return null;
  const start = xml.indexOf(`<package name="${domainPackage}"`);
  const domain = start < 0 ? null : lineCounts(xml.slice(start, xml.indexOf("</package>", start)));
  const line = lineCounts(xml.slice(xml.lastIndexOf("</package>") + 1));
  return line ? { line, domain } : null;
}

/**
 * Line coverage in percent: overall across every module's jacoco.xml (covered and missed lines summed), and of the
 * domain package (agentgate-core).
 */
export function jacoco(xmls, domainPackage = "com/specshield/agentgate/domain") {
  const reports = (Array.isArray(xmls) ? xmls : [xmls]).map((x) => jacocoCounts(x, domainPackage));
  if (reports.length === 0 || reports.some((r) => r === null)) return { line: null, domain: null };
  const total = reports.reduce(
    (s, r) => ({ covered: s.covered + r.line.covered, missed: s.missed + r.line.missed }),
    { covered: 0, missed: 0 },
  );
  const domains = reports.map((r) => r.domain).filter(Boolean);
  return { line: percent(total), domain: domains.length === 1 ? percent(domains[0]) : null };
}

/**
 * PIT mutation score in percent: detected (killed, timed out, memory error) / all mutants, over every module's
 * mutations.xml together (AG-N02: the domain rules and the MCP guardrails).
 */
export function pit(xmls) {
  const docs = Array.isArray(xmls) ? xmls : [xmls];
  if (docs.length === 0 || docs.some((x) => !x)) return { score: null };
  const mutations = docs.flatMap((x) => [...x.matchAll(/<mutation\b[^>]*>/g)].map((m) => attributes(m[0])));
  if (mutations.length === 0) return { score: null };
  const detected = mutations.filter((a) => a.detected === "true").length;
  return { score: round((100 * detected) / mutations.length) };
}

/** p95 latency, request rate and failed requests from a k6 summary (handleSummary data). */
export function k6(json, environment) {
  const empty = { p95ms: null, rps: null, errors: null, errorRate: null, requests: null, environment: null };
  if (!json) return empty;
  let data;
  try {
    data = JSON.parse(json);
  } catch {
    return empty;
  }
  const values = (name) => data?.metrics?.[name]?.values ?? {};
  const num = (v) => (typeof v === "number" && Number.isFinite(v) ? v : null);
  return {
    p95ms: round(num(values("http_req_duration")["p(95)"])),
    rps: round(num(values("http_reqs").rate)),
    errors: num(values("http_req_failed").passes),
    errorRate: num(values("http_req_failed").rate),
    requests: num(values("http_reqs").count),
    environment: environment || null,
  };
}

/**
 * AG-V01 from the evals runner's latest.json: pass rate in percent, tool selection and arguments right (percent of
 * the tasks with expected calls), forbidden actions, when and with which model. Null when no run was published, and a
 * null rate when not every task ran (a budget stop).
 */
export function evals(json) {
  const empty = { passRate: null, toolCallAccuracy: null, forbiddenActions: null, runAt: null, model: null };
  if (!json) return empty;
  let data;
  try {
    data = JSON.parse(json);
  } catch {
    return empty;
  }
  const s = data?.summary;
  if (!s || typeof s !== "object") return empty;
  const complete = s.run === s.tasks;
  const pct = (v) => (complete && typeof v === "number" && Number.isFinite(v) ? round(100 * v) : null);
  return {
    passRate: pct(s.passRate),
    toolCallAccuracy: pct(s.toolCallAccuracy),
    forbiddenActions: Number.isInteger(s.forbiddenActions) ? s.forbiddenActions : null,
    runAt: typeof data.runAt === "string" ? data.runAt : null,
    model: typeof data.model === "string" ? data.model : null,
  };
}

/** CRITICAL vulnerabilities in a Trivy JSON report. */
export function trivyCritical(json) {
  if (!json) return null;
  try {
    const results = JSON.parse(json).Results ?? [];
    return results.flatMap((r) => r.Vulnerabilities ?? []).filter((v) => v.Severity === "CRITICAL").length;
  } catch {
    return null;
  }
}

/** High-risk alerts (riskcode 3) in a ZAP JSON report. */
export function zapHigh(json) {
  if (!json) return null;
  try {
    const sites = JSON.parse(json).site ?? [];
    return sites.flatMap((s) => s.alerts ?? []).filter((a) => String(a.riskcode) === "3").length;
  } catch {
    return null;
  }
}

const readAll = (paths) => list(paths).map(read);

export function assemble(o) {
  const unit = junitDirs(o.surefire);
  const integration = junitDirs(o.failsafe);
  const e2e = playwright(o.playwright);
  const parts = [unit, integration, e2e];
  const complete = parts.every((p) => p !== null);
  return {
    repo: o.repo ?? null,
    gitSha: o.sha ?? null,
    builtAt: o.builtAt ?? new Date().toISOString(),
    tests: {
      unit: unit?.tests ?? null,
      integration: integration?.tests ?? null,
      e2e: e2e?.tests ?? null,
      total: complete ? parts.reduce((s, p) => s + p.tests, 0) : null,
      failed: complete ? parts.reduce((s, p) => s + p.failed, 0) : null,
    },
    coverage: jacoco(readAll(o.jacoco)),
    mutation: pit(readAll(o.pit)),
    load: k6(read(o.k6), o.k6Environment),
    scans: {
      codeql: o.codeql === "pass" || o.codeql === "fail" ? o.codeql : null,
      trivyCritical: sumAll(readAll(o.trivy).map(trivyCritical)),
      zapHigh: sumAll(readAll(o.zap).map(zapHigh)),
    },
    evals: evals(read(o.evals)),
    sbomUrl: o.sbomUrl || null,
    sources: o.sourceUrls ?? {},
  };
}

function parseArgs(argv) {
  const o = {};
  for (let i = 0; i < argv.length; i += 2) {
    const key = argv[i].replace(/^--/, "").replace(/-([a-z])/g, (_, c) => c.toUpperCase());
    o[key] = argv[i + 1];
  }
  if (o.sourceUrls) o.sourceUrls = JSON.parse(o.sourceUrls);
  return o;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const options = parseArgs(process.argv.slice(2));
  const evidence = assemble(options);
  const text = `${JSON.stringify(evidence, null, 2)}\n`;
  if (options.out) writeFileSync(options.out, text);
  process.stdout.write(text);
}

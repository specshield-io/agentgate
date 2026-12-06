/** What the playground backend streams (TraceEvent in agentgate-playground). Ticket text in it is untrusted. */
export interface Usage {
  inputTokens: number;
  outputTokens: number;
  cacheWriteTokens: number;
  cacheReadTokens: number;
}

export interface Done {
  stopReason: string;
  model: string;
  /** Null when the run hit its deadline: the usage is not known yet. */
  usage: Usage | null;
  estimatedCostUsd: string | null;
  costIsEstimate: boolean;
}

export type TraceEvent =
  | { event: "run"; data: { model: string; task: string } }
  | { event: "text"; data: { index: number; delta: string } }
  | { event: "tool_use"; data: { id: string; name: string; server: string; input: unknown } }
  | {
      event: "tool_result";
      data: { toolUseId: string; isError: boolean; summary: string; truncated: boolean };
    }
  | { event: "fallback"; data: { from: string; to: string } }
  | { event: "refusal"; data: { message: string; category: string | null } }
  | { event: "error"; data: { message: string; code: string } }
  | { event: "done"; data: Done };

export type Step =
  | { kind: "tool_use"; id: string; name: string; input: unknown }
  | { kind: "tool_result"; toolUseId: string; isError: boolean; summary: string; truncated: boolean }
  | { kind: "note"; index: number; text: string }
  | { kind: "fallback"; from: string; to: string };

export interface Trace {
  /** Tool calls, their results, Claude's notes between them and fallbacks, in the order they arrived. */
  steps: Step[];
  /** Claude's text after its last tool result: the final answer. */
  answer: string;
  refusal: string | null;
  error: string | null;
  done: Done | null;
}

const KNOWN = new Set(["run", "text", "tool_use", "tool_result", "fallback", "refusal", "error", "done"]);

/** Parses one SSE event; unknown or malformed events are dropped rather than breaking the panel. */
export function toTraceEvent(event: string, data: string): TraceEvent | null {
  if (!KNOWN.has(event)) return null;
  try {
    return { event, data: JSON.parse(data) } as TraceEvent;
  } catch {
    return null;
  }
}

/** Folds the events into the trace: text pieces of one block become one note; the last notes are the answer. */
export function toTrace(events: TraceEvent[]): Trace {
  const steps: Step[] = [];
  let refusal: string | null = null;
  let error: string | null = null;
  let done: Done | null = null;
  for (const e of events) {
    switch (e.event) {
      case "text": {
        const last = steps.at(-1);
        if (last?.kind === "note" && last.index === e.data.index) last.text += e.data.delta;
        else steps.push({ kind: "note", index: e.data.index, text: e.data.delta });
        break;
      }
      case "tool_use":
        steps.push({ kind: "tool_use", id: e.data.id, name: e.data.name, input: e.data.input });
        break;
      case "tool_result":
        steps.push({ kind: "tool_result", ...e.data });
        break;
      case "fallback":
        steps.push({ kind: "fallback", from: e.data.from, to: e.data.to });
        break;
      case "refusal":
        refusal = e.data.message;
        break;
      case "error":
        error = e.data.message;
        break;
      case "done":
        done = e.data;
        break;
    }
  }
  let lastTool = -1;
  steps.forEach((s, i) => {
    if (s.kind !== "note") lastTool = i;
  });
  const answer = steps
    .slice(lastTool + 1)
    .map((s) => (s.kind === "note" ? s.text : ""))
    .join("\n\n")
    .trim();
  return { steps: steps.slice(0, lastTool + 1), answer, refusal, error, done };
}

/** "$0.0098" from "0.009800": enough digits to show a fraction of a cent. */
export function formatUsd(value: string): string {
  const n = Number(value);
  if (!Number.isFinite(n)) return value;
  return `$${n < 0.01 ? n.toFixed(4) : n.toFixed(2)}`;
}

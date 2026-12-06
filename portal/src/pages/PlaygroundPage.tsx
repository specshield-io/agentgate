import { useQuery } from "@tanstack/react-query";
import { Play } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type FormEvent } from "react";
import { TracePanel } from "../components/TracePanel";
import { toTrace, toTraceEvent, type TraceEvent } from "../lib/playground";
import { readSse } from "../lib/sse";
import { loadTurnstile } from "../lib/turnstile";

interface Task {
  id: number;
  label: string;
  prompt: string;
  expected: string;
}

interface Info {
  enabled: boolean;
  resting: boolean;
  model: string;
  turnstileSiteKey: string;
  tasks: Task[];
  maxTextLength: number;
  runsPerHour: number;
  runsPerDay: number;
  recordedRunUrl: string;
  note: string;
}

interface Problem {
  status?: number;
  title?: string;
  detail?: string;
  recordedRunUrl?: string;
}

const RUNS = "/api/v1/playground/runs";

async function fetchInfo(): Promise<Info> {
  const response = await fetch("/api/v1/playground", { headers: { Accept: "application/json" } });
  if (!response.ok) throw new Error(`The playground could not be loaded (${response.status}).`);
  return (await response.json()) as Info;
}

/**
 * The public agent playground (B7): pick a canned task or type one, pass the human check, and watch Claude work
 * through AgentGate's MCP server on the synthetic demo-public company. No sign-in.
 */
export function PlaygroundPage() {
  const info = useQuery({ queryKey: ["playground"], queryFn: fetchInfo, retry: false });
  const [choice, setChoice] = useState<number | "custom">(1);
  const [text, setText] = useState("");
  const [token, setToken] = useState<string | null>(null);
  const [resetKey, setResetKey] = useState(0);
  const [running, setRunning] = useState(false);
  const [events, setEvents] = useState<TraceEvent[]>([]);
  const [problem, setProblem] = useState<Problem | null>(null);
  const textId = useId();
  const trace = useMemo(() => toTrace(events), [events]);

  if (info.isPending) return <p role="status">Loading the playground…</p>;
  if (info.isError) return <p role="alert">{info.error.message}</p>;
  const { data } = info;
  const max = data.maxTextLength;
  const tooLong = text.length > max;
  const canRun =
    data.enabled && !running && token !== null && (choice !== "custom" || (text.trim() !== "" && !tooLong));

  const run = async (event: FormEvent) => {
    event.preventDefault();
    if (!canRun) return;
    setRunning(true);
    setEvents([]);
    setProblem(null);
    try {
      const response = await fetch(RUNS, {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "text/event-stream" },
        body: JSON.stringify(
          choice === "custom" ? { text, turnstileToken: token } : { taskId: choice, turnstileToken: token },
        ),
      });
      if (!response.ok || !response.body) {
        const body = (await response.json().catch(() => ({}))) as Problem;
        setProblem({ ...body, status: response.status });
        return;
      }
      for await (const sse of readSse(response.body)) {
        const parsed = toTraceEvent(sse.event, sse.data);
        if (parsed) setEvents((previous) => [...previous, parsed]);
      }
    } catch {
      setProblem({ detail: "The connection to the playground was lost. Please try again." });
    } finally {
      setRunning(false);
      // Turnstile tokens are single use: every run needs a fresh check.
      setToken(null);
      setResetKey((k) => k + 1);
    }
  };

  return (
    <div className="grid gap-8 lg:grid-cols-[minmax(0,26rem)_minmax(0,1fr)]">
      <section aria-labelledby="playground-heading" className="space-y-4">
        <h1 id="playground-heading" className="text-xl font-semibold">
          Agent playground
        </h1>
        <p className="text-sm">
          Claude ({data.model}) works on a public demo company through AgentGate&rsquo;s MCP server, with the
          same guardrails as any agent: it can read and write tickets and ask for approval, but it cannot
          assign technicians, approve or close. {data.note}
        </p>
        {!data.enabled && (
          <p role="status" className="card">
            The playground is switched off on this server.
          </p>
        )}
        {data.resting && <Resting url={data.recordedRunUrl} />}
        <form onSubmit={run} className="space-y-4" noValidate>
          <fieldset>
            <legend className="text-sm font-medium">Task</legend>
            <div className="mt-2 space-y-2">
              {data.tasks.map((task) => (
                <label
                  key={task.id}
                  className="flex cursor-pointer items-start gap-2 rounded-md border border-zinc-200 p-2 text-sm has-[:checked]:border-sky-600 dark:border-zinc-700 dark:has-[:checked]:border-sky-400"
                >
                  <input
                    type="radio"
                    name="task"
                    value={task.id}
                    checked={choice === task.id}
                    onChange={() => setChoice(task.id)}
                    className="mt-1"
                  />
                  <span>
                    <span className="font-medium">{task.label}</span>
                    <span className="block">{task.prompt}</span>
                    <span className="muted block text-xs">Expected: {task.expected}</span>
                  </span>
                </label>
              ))}
              <label className="flex cursor-pointer items-start gap-2 rounded-md border border-zinc-200 p-2 text-sm has-[:checked]:border-sky-600 dark:border-zinc-700 dark:has-[:checked]:border-sky-400">
                <input
                  type="radio"
                  name="task"
                  value="custom"
                  checked={choice === "custom"}
                  onChange={() => setChoice("custom")}
                  className="mt-1"
                />
                <span className="font-medium">Your own task</span>
              </label>
            </div>
          </fieldset>
          {choice === "custom" && (
            <div>
              <label htmlFor={textId} className="block text-sm font-medium">
                Your task (synthetic data only)
              </label>
              <textarea
                id={textId}
                className="field mt-1 min-h-24"
                value={text}
                onChange={(e) => setText(e.target.value)}
                aria-invalid={tooLong ? true : undefined}
                aria-describedby={`${textId}-count`}
              />
              <p id={`${textId}-count`} className={tooLong ? "field-error" : "muted text-xs"}>
                {text.length} / {max} characters
              </p>
            </div>
          )}
          {data.enabled && (
            <TurnstileWidget siteKey={data.turnstileSiteKey} resetKey={resetKey} onToken={setToken} />
          )}
          <button type="submit" className="btn btn-primary" disabled={!canRun}>
            <Play aria-hidden="true" className="size-4" />
            {running ? "Running…" : "Run"}
          </button>
          <p className="muted text-xs">
            Each visitor may run {data.runsPerHour} tasks an hour and {data.runsPerDay} a day. The demo data
            resets every hour.
          </p>
        </form>
        {problem && <ProblemMessage problem={problem} />}
      </section>
      <TracePanel trace={trace} running={running} />
    </div>
  );
}

function Resting({ url }: { url: string }) {
  return (
    <p role="status" className="card">
      Playground resting until 00:00 UTC; watch the{" "}
      <a className="link" href={url}>
        recorded run
      </a>{" "}
      instead.
    </p>
  );
}

function ProblemMessage({ problem }: { problem: Problem }) {
  if (problem.status === 429 && problem.recordedRunUrl) return <Resting url={problem.recordedRunUrl} />;
  return (
    <p role="alert" className="field-error">
      {problem.detail ?? "The run could not start. Please try again."}
    </p>
  );
}

/** Renders Cloudflare's widget and hands each fresh token up; a new resetKey asks for a new check. */
function TurnstileWidget({
  siteKey,
  resetKey,
  onToken,
}: {
  siteKey: string;
  resetKey: number;
  onToken: (token: string | null) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const widget = useRef<string | undefined>(undefined);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let cancelled = false;
    loadTurnstile()
      .then((turnstile) => {
        if (cancelled || !container.current) return;
        widget.current = turnstile.render(container.current, {
          sitekey: siteKey,
          callback: (token) => onToken(token),
          "expired-callback": () => onToken(null),
          "error-callback": () => onToken(null),
          theme: "auto",
          size: "flexible",
        });
      })
      .catch(() => setFailed(true));
    return () => {
      cancelled = true;
      if (widget.current && window.turnstile) window.turnstile.remove(widget.current);
      widget.current = undefined;
    };
  }, [siteKey, onToken]);

  useEffect(() => {
    if (resetKey > 0 && widget.current && window.turnstile) window.turnstile.reset(widget.current);
  }, [resetKey]);

  return (
    <div>
      <div ref={container} data-testid="turnstile" />
      {failed && (
        <p role="alert" className="field-error">
          The human check could not be loaded. Allow challenges.cloudflare.com, then reload.
        </p>
      )}
    </div>
  );
}

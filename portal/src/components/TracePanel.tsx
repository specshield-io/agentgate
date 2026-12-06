import { AlertTriangle, ArrowRightLeft, MessageSquareText, Wrench } from "lucide-react";
import { formatUsd, type Trace } from "../lib/playground";

/**
 * The live trace: each MCP tool call with its arguments and each result, in order, then the answer, the tokens used
 * and the estimated cost. Everything is rendered as text: tool results can hold ticket text, which is untrusted.
 */
export function TracePanel({ trace, running }: { trace: Trace; running: boolean }) {
  const { steps, answer, refusal, error, done } = trace;
  return (
    <section aria-labelledby="trace-heading" className="space-y-4">
      <h2 id="trace-heading" className="text-lg font-semibold">
        Trace
      </h2>
      {steps.length === 0 && !answer && !refusal && !error && (
        <p className="muted text-sm">
          {running ? "Waiting for Claude…" : "Run a task to see each tool call."}
        </p>
      )}
      <ol aria-label="Tool calls and results" aria-live="polite" className="space-y-2">
        {steps.map((step, i) => (
          <li key={i} data-testid="trace-step" data-kind={step.kind} className="card p-3 text-sm">
            {step.kind === "tool_use" && (
              <>
                <p className="flex items-center gap-2 font-medium">
                  <Wrench aria-hidden="true" className="size-4" />
                  Tool call: <code className="font-mono">{step.name}</code>
                </p>
                <pre className="mt-2 overflow-x-auto rounded bg-zinc-100 p-2 text-xs whitespace-pre-wrap break-words dark:bg-zinc-900">
                  {JSON.stringify(step.input, null, 2)}
                </pre>
              </>
            )}
            {step.kind === "tool_result" && (
              <>
                <p className="flex items-center gap-2 font-medium">
                  {step.isError ? (
                    <>
                      <AlertTriangle aria-hidden="true" className="size-4 text-amber-600" />
                      Tool result: <span className="text-amber-700 dark:text-amber-400">error</span>
                    </>
                  ) : (
                    "Tool result"
                  )}
                </p>
                <pre className="mt-2 overflow-x-auto rounded bg-zinc-100 p-2 text-xs whitespace-pre-wrap break-words dark:bg-zinc-900">
                  {step.summary}
                </pre>
                {step.truncated && <p className="muted mt-1 text-xs">Shortened for the trace.</p>}
              </>
            )}
            {step.kind === "note" && (
              <p className="flex items-start gap-2">
                <MessageSquareText aria-hidden="true" className="muted mt-0.5 size-4 shrink-0" />
                <span className="whitespace-pre-wrap">{step.text}</span>
              </p>
            )}
            {step.kind === "fallback" && (
              <p className="flex items-center gap-2">
                <ArrowRightLeft aria-hidden="true" className="size-4" />
                {step.from} declined; re-run on {step.to}.
              </p>
            )}
          </li>
        ))}
      </ol>
      {(answer || refusal || error) && (
        <div className="card space-y-2" aria-live="polite">
          <h3 className="font-semibold">Answer</h3>
          {answer && (
            <p data-testid="answer" className="whitespace-pre-wrap">
              {answer}
            </p>
          )}
          {refusal && <p role="status">{refusal}</p>}
          {error && (
            <p role="alert" className="field-error">
              {error}
            </p>
          )}
        </div>
      )}
      {done && (
        <dl data-testid="usage" className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          <dt className="muted">Model</dt>
          <dd>{done.model}</dd>
          <dt className="muted">Tokens</dt>
          <dd>
            {done.usage
              ? `${done.usage.inputTokens.toLocaleString("en")} in · ${done.usage.outputTokens.toLocaleString("en")} out`
              : "not known yet (the run was stopped)"}
          </dd>
          <dt className="muted">Cost</dt>
          <dd>
            {done.estimatedCostUsd ? (
              <>
                {formatUsd(done.estimatedCostUsd)}{" "}
                <span className="muted">(estimate from list prices, not a bill)</span>
              </>
            ) : (
              "not known yet"
            )}
          </dd>
        </dl>
      )}
    </section>
  );
}

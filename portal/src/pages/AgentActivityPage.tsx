import { When } from "../components/When";
import { AlertDialog, Switch } from "radix-ui";
import { Pause, Play, Power } from "lucide-react";
import { useId, useState } from "react";
import { describe, type AgentCall, type Person } from "../api/client";
import { useAgentAccess, useAgentActivity, usePeople, useSetAgentAccess } from "../api/queries";
import { peopleById } from "../lib/labels";
import { useToast } from "../state/toast";

/** The kill switch for AI agents, and a live feed of every MCP tool call they make for this company. */
export function AgentActivityPage() {
  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold">Agent activity</h1>
        <p className="muted mt-1 text-sm">
          What AI agents do through the MCP server for your company, as it happens. Arguments are shown
          redacted, as they were recorded.
        </p>
      </div>
      <AgentAccessCard />
      <ActivityFeed />
    </div>
  );
}

function AgentAccessCard() {
  const access = useAgentAccess();
  const change = useSetAgentAccess();
  const people = peopleById(usePeople().data);
  const toast = useToast();
  const [pending, setPending] = useState<boolean | null>(null);
  const switchId = useId();
  const enabled = access.data?.enabled ?? true;
  const changedBy = access.data?.updatedBy ? people.get(access.data.updatedBy)?.displayName : undefined;

  const confirm = () => {
    if (pending === null) return;
    const next = pending;
    change.mutate(next, {
      onSuccess: () =>
        toast({
          variant: next ? "success" : "info",
          title: next ? "AI agent access is on" : "AI agent access is off",
          description: next ? "Agents can call tools again." : "Every tool call now answers “disabled”.",
        }),
      onError: (e) =>
        toast({ variant: "error", title: "Could not change agent access", description: describe(e) }),
      onSettled: () => setPending(null),
    });
  };

  return (
    <section aria-labelledby={`${switchId}-heading`} className="card">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 id={`${switchId}-heading`} className="flex items-center gap-2 font-semibold">
            <Power aria-hidden="true" className="size-4" />
            AI agent access (kill switch)
          </h2>
          <p className="mt-1 text-sm" data-testid="agent-access-state">
            {access.isPending
              ? "Loading…"
              : enabled
                ? "On: agents can call tools within their users’ rights."
                : "Off: every agent tool call answers “disabled”."}
          </p>
          {access.data?.updatedAt && (
            <p className="muted text-xs">
              Last changed <When iso={access.data.updatedAt} />
              {changedBy ? ` by ${changedBy}` : ""}
            </p>
          )}
        </div>
        <div className="flex items-center gap-3">
          <label htmlFor={switchId} className="text-sm font-medium">
            Allow AI agents
          </label>
          <Switch.Root
            id={switchId}
            checked={enabled}
            disabled={access.isPending || change.isPending}
            onCheckedChange={(next) => setPending(next)}
            className="relative h-6 w-11 shrink-0 rounded-full bg-zinc-400 transition-colors focus-ring disabled:opacity-60 data-[state=checked]:bg-emerald-700 dark:bg-zinc-600 dark:data-[state=checked]:bg-emerald-600"
          >
            <Switch.Thumb className="block size-5 translate-x-0.5 rounded-full bg-white shadow transition-transform data-[state=checked]:translate-x-[1.375rem]" />
          </Switch.Root>
        </div>
      </div>

      <AlertDialog.Root open={pending !== null} onOpenChange={(open) => !open && setPending(null)}>
        <AlertDialog.Portal>
          <AlertDialog.Overlay className="fixed inset-0 z-40 bg-zinc-950/50" />
          <AlertDialog.Content className="fixed top-1/2 left-1/2 z-50 w-[calc(100vw-1.5rem)] max-w-md -translate-x-1/2 -translate-y-1/2 rounded-lg bg-white p-5 shadow-xl ring-1 ring-zinc-200 dark:bg-zinc-900 dark:ring-zinc-700">
            <AlertDialog.Title className="text-lg font-semibold">
              {pending ? "Turn AI agent access on?" : "Turn AI agent access off?"}
            </AlertDialog.Title>
            <AlertDialog.Description className="mt-2 text-sm">
              {pending
                ? "AI agents can call tools again for everyone in your company, within each user’s rights."
                : "Within a second, every AI agent tool call for your company answers “disabled”, whoever connected it. People are not affected."}
            </AlertDialog.Description>
            <div className="mt-5 flex justify-end gap-2">
              <AlertDialog.Cancel className="btn">Cancel</AlertDialog.Cancel>
              <AlertDialog.Action
                className={pending ? "btn btn-primary" : "btn btn-danger"}
                onClick={confirm}
              >
                {pending ? "Turn on" : "Turn off"}
              </AlertDialog.Action>
            </div>
          </AlertDialog.Content>
        </AlertDialog.Portal>
      </AlertDialog.Root>
    </section>
  );
}

function ActivityFeed() {
  const [live, setLive] = useState(true);
  const [page, setPage] = useState(0);
  const activity = useAgentActivity(page, live && page === 0);
  const people = peopleById(usePeople().data);
  const data = activity.data;
  const totalPages = Number(data?.totalPages ?? 0);

  return (
    <section aria-labelledby="feed-heading">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="feed-heading" className="font-semibold">
          Tool calls{" "}
          {live && page === 0 && (
            <span className="ml-1 inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2 py-0.5 text-xs font-medium text-emerald-900 dark:bg-emerald-950 dark:text-emerald-100">
              <span aria-hidden="true" className="size-1.5 rounded-full bg-emerald-600" />
              Live
            </span>
          )}
        </h2>
        <button type="button" className="btn" aria-pressed={!live} onClick={() => setLive((v) => !v)}>
          {live ? (
            <Pause aria-hidden="true" className="size-4" />
          ) : (
            <Play aria-hidden="true" className="size-4" />
          )}
          {live ? "Pause updates" : "Resume updates"}
        </button>
      </div>
      {activity.isError && (
        <p role="alert" className="mt-3">
          The feed could not be loaded: {describe(activity.error)}
        </p>
      )}
      <p className="muted mt-2 text-sm">{data ? `${data.totalItems} calls recorded` : "Loading…"}</p>
      {/* Two stacked columns: the feed reads on a 360 px screen without sideways scrolling. */}
      {(data?.items.length ?? 0) > 0 && (
        <div className="mt-2 rounded-lg border border-zinc-200 dark:border-zinc-800">
          <table className="w-full table-fixed text-left text-sm">
            <caption className="sr-only">AI agent tool calls, newest first</caption>
            <thead className="bg-zinc-50 text-xs dark:bg-zinc-900">
              <tr>
                <th scope="col" className="w-2/5 px-3 py-2 font-medium sm:w-1/3">
                  Tool, result, when
                </th>
                <th scope="col" className="px-3 py-2 font-medium">
                  Client, acting for, arguments (redacted)
                </th>
              </tr>
            </thead>
            <tbody>
              {(data?.items ?? []).map((c, i) => (
                <CallRow key={`${c.at}-${c.correlationId}-${i}`} call={c} people={people} />
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data?.items.length === 0 && <p className="mt-3">No agent has called a tool yet.</p>}
      <nav aria-label="Tool call pages" className="mt-3 flex items-center gap-3 text-sm">
        <button type="button" className="btn" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
          Newer
        </button>
        <span>
          Page {totalPages === 0 ? 0 : page + 1} of {totalPages}
        </span>
        <button
          type="button"
          className="btn"
          disabled={page + 1 >= totalPages}
          onClick={() => setPage((p) => p + 1)}
        >
          Older
        </button>
      </nav>
    </section>
  );
}

function CallRow({ call, people }: { call: AgentCall; people: Map<string, Person> }) {
  const ok = call.resultStatus === "ok";
  return (
    <tr data-testid="agent-call" className="border-t border-zinc-200 align-top dark:border-zinc-800">
      <td className="px-3 py-2 break-words">
        <div className="font-mono text-xs font-medium">{call.tool}</div>
        <div className="mt-1 flex flex-wrap items-center gap-2">
          <span
            data-testid="agent-call-result"
            className={`rounded px-1.5 py-0.5 text-xs font-medium ${
              ok
                ? "bg-emerald-100 text-emerald-900 dark:bg-emerald-950 dark:text-emerald-100"
                : "bg-rose-100 text-rose-900 dark:bg-rose-950 dark:text-rose-100"
            }`}
          >
            {call.resultStatus}
          </span>
          <span className="muted text-xs">{call.latencyMs} ms</span>
        </div>
        <div className="muted mt-1 text-xs">
          <When iso={call.at} />
        </div>
      </td>
      <td className="px-3 py-2">
        <div className="font-mono text-xs break-all">
          <span className="sr-only">Client </span>
          {call.clientId}
        </div>
        <div className="text-xs">for {people.get(call.subject)?.displayName ?? "an unknown user"}</div>
        <code
          className="mt-1 block font-mono text-xs break-all"
          title={`SHA-256 of the arguments: ${call.argsSha256}`}
        >
          {JSON.stringify(call.argsRedacted)}
        </code>
      </td>
    </tr>
  );
}

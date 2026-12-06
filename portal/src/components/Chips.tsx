import { Bot, User } from "lucide-react";
import type { Actor, Person, Priority, TicketStatus } from "../api/client";
import { actorLabel, ROLE_LABEL, STATUS_LABEL } from "../lib/labels";

const STATUS_STYLE: Record<TicketStatus, string> = {
  NEW: "bg-sky-100 text-sky-900 ring-sky-300 dark:bg-sky-950 dark:text-sky-100 dark:ring-sky-800",
  ASSIGNED:
    "bg-indigo-100 text-indigo-900 ring-indigo-300 dark:bg-indigo-950 dark:text-indigo-100 dark:ring-indigo-800",
  IN_PROGRESS:
    "bg-amber-100 text-amber-950 ring-amber-300 dark:bg-amber-950 dark:text-amber-100 dark:ring-amber-800",
  COMPLETION_REQUESTED:
    "bg-violet-100 text-violet-900 ring-violet-300 dark:bg-violet-950 dark:text-violet-100 dark:ring-violet-800",
  CLOSED:
    "bg-emerald-100 text-emerald-900 ring-emerald-300 dark:bg-emerald-950 dark:text-emerald-100 dark:ring-emerald-800",
  CANCELLED: "bg-zinc-100 text-zinc-800 ring-zinc-300 dark:bg-zinc-800 dark:text-zinc-100 dark:ring-zinc-600",
};

export function StatusChip({ status }: { status: TicketStatus }) {
  return (
    <span
      data-testid="status-chip"
      className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap ring-1 ${STATUS_STYLE[status]}`}
    >
      {STATUS_LABEL[status]}
    </span>
  );
}

export function PriorityLabel({ priority }: { priority: Priority }) {
  const urgent = priority === "URGENT" || priority === "HIGH";
  return (
    <span className={`text-xs font-medium ${urgent ? "text-rose-800 dark:text-rose-300" : "muted"}`}>
      {priority[0] + priority.slice(1).toLowerCase()} priority
    </span>
  );
}

/**
 * Who asked: "Requested by AI agent (client: X)" for an agent, "Requested by Staff: name" for a person. The agent
 * badge is deliberately loud: a supervisor must see at a glance that a machine asked.
 */
export function RequestedByBadge({ actor, people }: { actor: Actor; people: Map<string, Person> }) {
  if (actor.type === "AGENT") {
    return (
      <span
        data-testid="requested-by"
        className="inline-flex max-w-full items-center gap-1.5 rounded-md bg-fuchsia-100 px-2 py-1 text-sm font-semibold text-fuchsia-950 ring-1 ring-fuchsia-400 dark:bg-fuchsia-950 dark:text-fuchsia-100 dark:ring-fuchsia-700"
      >
        <Bot aria-hidden="true" className="size-4 shrink-0" />
        <span className="min-w-0 wrap-anywhere">
          Requested by AI agent (client: {actor.clientId ?? "unknown"})
        </span>
      </span>
    );
  }
  const person = people.get(actor.userId);
  return (
    <span
      data-testid="requested-by"
      className="inline-flex items-center gap-1.5 rounded-md bg-zinc-100 px-2 py-1 text-sm font-medium text-zinc-900 ring-1 ring-zinc-300 dark:bg-zinc-800 dark:text-zinc-100 dark:ring-zinc-600"
    >
      <User aria-hidden="true" className="size-4" />
      Requested by {person ? `${ROLE_LABEL[person.role]}: ${person.displayName}` : "a person"}
    </span>
  );
}

/** Person or agent, compact, for tables. */
export function ActorCell({ actor, people }: { actor: Actor; people?: Map<string, Person> }) {
  const Icon = actor.type === "AGENT" ? Bot : User;
  return (
    <span className="inline-flex max-w-full items-center gap-1.5">
      <Icon aria-hidden="true" className="size-4 shrink-0" />
      {/* Generated client ids have no break points: let them wrap anywhere rather than widen the page. */}
      <span className="min-w-0 wrap-anywhere">{actorLabel(actor, people)}</span>
    </span>
  );
}

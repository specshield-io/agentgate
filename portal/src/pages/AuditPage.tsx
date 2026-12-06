import { When } from "../components/When";
import { Download } from "lucide-react";
import { useId, useState } from "react";
import { describe, downloadCsv } from "../api/client";
import { useAudit, usePeople, useTechnicians } from "../api/queries";
import { ActorCell } from "../components/Chips";
import { useOpenTicket } from "../lib/useOpenTicket";
import { diffSummaries } from "../lib/diff";
import { actionLabel, peopleById, STATUS_LABEL } from "../lib/labels";
import { useToast } from "../state/toast";

type Filter = "ALL" | "HUMAN" | "AGENT";

const FILTERS: { value: Filter; label: string }[] = [
  { value: "ALL", label: "Everyone" },
  { value: "HUMAN", label: "People (HUMAN)" },
  { value: "AGENT", label: "AI agents (AGENT)" },
];

/** The company's append-only audit trail, newest first, filtered by who acted. */
export function AuditPage() {
  const [filter, setFilter] = useState<Filter>("ALL");
  const [page, setPage] = useState(0);
  const audit = useAudit(filter, page);
  const people = peopleById(usePeople().data);
  const technicians = useTechnicians().data ?? [];
  const open = useOpenTicket();
  const toast = useToast();
  const legendId = useId();
  const [exporting, setExporting] = useState(false);

  const exportCsv = async () => {
    setExporting(true);
    try {
      await downloadCsv(
        `/api/v1/audit/export.csv${filter === "ALL" ? "" : `?actorType=${filter}`}`,
        `agentgate-audit${filter === "ALL" ? "" : `-${filter.toLowerCase()}`}.csv`,
      );
    } catch (e) {
      toast({ variant: "error", title: "Export failed", description: describe(e) });
    } finally {
      setExporting(false);
    }
  };

  const value = (field: string, v: string | null) => {
    if (v === null) return "—";
    if (field === "status") return STATUS_LABEL[v as keyof typeof STATUS_LABEL] ?? v;
    if (field === "technician") return technicians.find((t) => t.id === v)?.name ?? v;
    return v;
  };
  const data = audit.data;
  const totalPages = Number(data?.totalPages ?? 0);

  return (
    <div>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">Audit log</h1>
          <p className="muted mt-1 text-sm">
            Every change to every ticket, newest first. Nothing here can be edited.
          </p>
        </div>
        <button type="button" className="btn" onClick={() => void exportCsv()} disabled={exporting}>
          <Download aria-hidden="true" className="size-4" />
          {exporting ? "Exporting…" : "Export CSV"}
        </button>
      </div>

      <fieldset className="mt-4" aria-labelledby={legendId}>
        <legend id={legendId} className="text-sm font-medium">
          Show changes by
        </legend>
        <div className="mt-1 flex flex-wrap gap-2">
          {FILTERS.map((f) => (
            <label
              key={f.value}
              className="inline-flex cursor-pointer items-center gap-2 rounded-md border border-zinc-300 px-3 py-1.5 text-sm has-[:checked]:border-sky-700 has-[:checked]:bg-sky-50 dark:border-zinc-700 dark:has-[:checked]:border-sky-400 dark:has-[:checked]:bg-sky-950"
            >
              <input
                type="radio"
                name="actor-filter"
                value={f.value}
                checked={filter === f.value}
                onChange={() => {
                  setFilter(f.value);
                  setPage(0);
                }}
              />
              {f.label}
            </label>
          ))}
        </div>
      </fieldset>

      {audit.isError && (
        <p role="alert" className="mt-4">
          The audit log could not be loaded: {describe(audit.error)}
        </p>
      )}
      <p className="muted mt-4 text-sm" aria-live="polite">
        {data ? `${data.totalItems} events` : "Loading…"}
      </p>
      {/* Two stacked columns: the log reads on a 360 px screen without sideways scrolling. */}
      <div className="mt-2 rounded-lg border border-zinc-200 dark:border-zinc-800">
        <table className="w-full table-fixed text-left text-sm">
          <caption className="sr-only">Audit events</caption>
          <thead className="bg-zinc-50 text-xs dark:bg-zinc-900">
            <tr>
              <th scope="col" className="w-2/5 px-3 py-2 font-medium sm:w-1/3">
                Who, when
              </th>
              <th scope="col" className="px-3 py-2 font-medium">
                Action, change
              </th>
            </tr>
          </thead>
          <tbody>
            {(data?.items ?? []).map((e, i) => (
              <tr
                key={`${e.at}-${i}`}
                data-testid="audit-row"
                data-actor-type={e.actor.type}
                className="border-t border-zinc-200 align-top dark:border-zinc-800"
              >
                <td className="px-3 py-2 break-words">
                  <ActorCell actor={e.actor} people={people} />
                  <div className="muted text-xs">
                    <When iso={e.at} />
                  </div>
                </td>
                <td className="px-3 py-2 break-words">
                  <div className="font-medium">{actionLabel(e.action)}</div>
                  {diffSummaries(e.before, e.after).map((c) => (
                    <div key={c.field}>
                      {c.field}: {value(c.field, c.before)} → {value(c.field, c.after)}
                    </div>
                  ))}
                  <button type="button" className="link mt-1 text-xs" onClick={() => open(e.ticketId)}>
                    View ticket
                    <span className="sr-only"> of this {actionLabel(e.action).toLowerCase()} event</span>
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <nav aria-label="Audit pages" className="mt-3 flex items-center gap-3 text-sm">
        <button type="button" className="btn" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
          Previous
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
          Next
        </button>
      </nav>
    </div>
  );
}

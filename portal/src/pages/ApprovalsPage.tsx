import { When } from "../components/When";
import { Check, X } from "lucide-react";
import { useId, useState, type FormEvent } from "react";
import { describe, type Approval, type Person, type Technician } from "../api/client";
import {
  useAudit,
  useDecide,
  usePendingApprovals,
  usePeople,
  useTechnicians,
  useTicket,
} from "../api/queries";
import { ActorCell, PriorityLabel, RequestedByBadge, StatusChip } from "../components/Chips";
import { Modal } from "../components/Modal";
import { useOpenTicket } from "../lib/useOpenTicket";
import { diffSummaries } from "../lib/diff";
import { actionLabel, peopleById, STATUS_LABEL } from "../lib/labels";
import { useToast } from "../state/toast";

/** Completion requests waiting for a human supervisor. Only here can work be approved; agents can only ask. */
export function ApprovalsPage() {
  const approvals = usePendingApprovals();
  const people = usePeople();
  const technicians = useTechnicians();
  const names = peopleById(people.data);
  const [rejecting, setRejecting] = useState<Approval | null>(null);

  return (
    <div>
      <h1 className="text-xl font-semibold">Approvals</h1>
      <p className="muted mt-1 text-sm">
        Completion requests waiting for your decision, oldest first. Check what changed before you approve:
        requests from AI agents are marked.
      </p>
      {approvals.isPending && (
        <p role="status" className="mt-4">
          Loading the queue…
        </p>
      )}
      {approvals.isError && (
        <p role="alert" className="mt-4">
          The queue could not be loaded: {describe(approvals.error)}
        </p>
      )}
      {approvals.data?.length === 0 && <p className="mt-4">Nothing is waiting for a decision.</p>}
      <ul className="mt-4 space-y-4">
        {(approvals.data ?? []).map((a) => (
          <ApprovalCard
            key={a.id}
            approval={a}
            people={names}
            technicians={technicians.data ?? []}
            onReject={() => setRejecting(a)}
          />
        ))}
      </ul>
      <RejectDialog approval={rejecting} onClose={() => setRejecting(null)} />
    </div>
  );
}

function ApprovalCard({
  approval,
  people,
  technicians,
  onReject,
}: {
  approval: Approval;
  people: Map<string, Person>;
  technicians: Technician[];
  onReject: () => void;
}) {
  const ticket = useTicket(approval.ticketId);
  const decide = useDecide();
  const toast = useToast();
  const open = useOpenTicket();
  const headingId = useId();
  const t = ticket.data;
  const byAgent = approval.requestedBy.type === "AGENT";

  const approve = () =>
    decide.mutate(
      { approval, approve: true },
      {
        onSuccess: () => toast({ variant: "success", title: `${t?.number ?? "Ticket"} approved and closed` }),
        onError: (e) => toast({ variant: "error", title: "Could not approve", description: describe(e) }),
      },
    );

  return (
    <li data-testid="approval" className="card" aria-labelledby={headingId}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0 space-y-2">
          <h2 id={headingId} className="text-base font-semibold break-words">
            {t ? (
              <button type="button" className="link text-left" onClick={() => open(t.id)}>
                <span className="font-mono">{t.number}</span>{" "}
                <span data-testid="approval-title">{t.title}</span>
              </button>
            ) : (
              "Loading ticket…"
            )}
          </h2>
          <div className="flex flex-wrap items-center gap-2">
            <RequestedByBadge actor={approval.requestedBy} people={people} />
            {t && <StatusChip status={t.status} />}
            {t && <PriorityLabel priority={t.priority} />}
          </div>
          <p className="muted text-xs">
            Requested <When iso={approval.requestedAt} />
          </p>
        </div>
        <div className="flex gap-2">
          <button type="button" className="btn btn-primary" onClick={approve} disabled={decide.isPending}>
            <Check aria-hidden="true" className="size-4" />
            Approve
          </button>
          <button type="button" className="btn" onClick={onReject} disabled={decide.isPending}>
            <X aria-hidden="true" className="size-4" />
            Reject
          </button>
        </div>
      </div>

      <div className="mt-3">
        <h3 className="text-sm font-semibold">{byAgent ? "Note from the AI agent" : "Note"}</h3>
        {byAgent && (
          <p className="muted text-xs">
            Written by the agent: a claim to check, not proof that the work is done.
          </p>
        )}
        <p data-testid="approval-note" className="mt-1 text-sm break-words whitespace-pre-wrap">
          {approval.note || <span className="muted">No note.</span>}
        </p>
      </div>

      <WhatChanged ticketId={approval.ticketId} people={people} technicians={technicians} />
    </li>
  );
}

/** The ticket's audited steps with the fields each one changed (status, technician), oldest first. */
function WhatChanged({
  ticketId,
  people,
  technicians,
}: {
  ticketId: string;
  people: Map<string, Person>;
  technicians: Technician[];
}) {
  const audit = useAudit("ALL", 0, ticketId);
  const steps = [...(audit.data?.items ?? [])].reverse();
  const value = (field: string, v: string | null) => {
    if (v === null) return "—";
    if (field === "status") return STATUS_LABEL[v as keyof typeof STATUS_LABEL] ?? v;
    if (field === "technician") return technicians.find((t) => t.id === v)?.name ?? v;
    return v;
  };
  return (
    <details className="mt-3" open>
      <summary className="cursor-pointer text-sm font-semibold">What changed</summary>
      {/* Two columns, each stacked, so the whole history fits a 360 px screen without sideways scrolling. */}
      <table className="mt-2 w-full table-fixed text-left text-sm" data-testid="approval-diff">
        <thead className="muted text-xs">
          <tr>
            <th scope="col" className="w-2/5 py-1 pr-3 font-medium">
              Who, when
            </th>
            <th scope="col" className="py-1 font-medium">
              Step, change
            </th>
          </tr>
        </thead>
        <tbody>
          {steps.map((e, i) => (
            <tr key={`${e.at}-${i}`} className="border-t border-zinc-200 align-top dark:border-zinc-800">
              <td className="py-1.5 pr-3 break-words">
                <ActorCell actor={e.actor} people={people} />
                <div className="muted text-xs">
                  <When iso={e.at} />
                </div>
              </td>
              <td className="py-1.5 break-words">
                <div className="font-medium">{actionLabel(e.action)}</div>
                {diffSummaries(e.before, e.after).map((c) => (
                  <div key={c.field}>
                    {c.field}: <del className="muted">{value(c.field, c.before)}</del> →{" "}
                    <ins className="no-underline">{value(c.field, c.after)}</ins>
                  </div>
                ))}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </details>
  );
}

function RejectDialog({ approval, onClose }: { approval: Approval | null; onClose: () => void }) {
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const decide = useDecide();
  const toast = useToast();
  const reasonId = useId();

  const close = () => {
    setReason("");
    setError(null);
    onClose();
  };
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!approval) return;
    const text = reason.trim();
    if (!text) {
      setError("Enter a reason for rejecting. The person or agent who asked will see it.");
      return;
    }
    if (text.length > 1000) {
      setError("Keep the reason to 1,000 characters or fewer.");
      return;
    }
    decide.mutate(
      { approval, approve: false, reason: text },
      {
        onSuccess: () => {
          toast({
            variant: "success",
            title: "Completion rejected",
            description: "The ticket is back in progress.",
          });
          close();
        },
        onError: (e) => setError(describe(e)),
      },
    );
  };

  return (
    <Modal
      open={approval !== null}
      onOpenChange={(open) => !open && close()}
      title="Reject the completion request"
      description="The ticket goes back to In progress. A reason is required."
    >
      <form onSubmit={submit} noValidate>
        <label htmlFor={reasonId} className="block text-sm font-medium">
          Reason *
        </label>
        <textarea
          id={reasonId}
          className="field mt-1 min-h-24"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${reasonId}-error` : undefined}
        />
        {error && (
          <p id={`${reasonId}-error`} role="alert" className="field-error">
            {error}
          </p>
        )}
        <div className="mt-4 flex justify-end gap-2">
          <button type="button" className="btn" onClick={close}>
            Cancel
          </button>
          <button type="submit" className="btn btn-danger" disabled={decide.isPending}>
            Reject
          </button>
        </div>
      </form>
    </Modal>
  );
}

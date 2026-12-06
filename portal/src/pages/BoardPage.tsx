import { GripVertical } from "lucide-react";
import { useId, useRef, useState, type DragEvent, type FormEvent, type RefObject } from "react";
import { describe, type Technician, type Ticket, type TicketStatus } from "../api/client";
import { useAssign, useRequestCompletion, useStart, useTechnicians, useTickets } from "../api/queries";
import { PriorityLabel } from "../components/Chips";
import { Modal } from "../components/Modal";
import { useOpenTicket } from "../lib/useOpenTicket";
import { STATUS_LABEL } from "../lib/labels";
import { useToast } from "../state/toast";

/** The board's columns, in workflow order. CLOSED and CANCELLED tickets are off the board. */
const COLUMNS: TicketStatus[] = ["NEW", "ASSIGNED", "IN_PROGRESS", "COMPLETION_REQUESTED"];

/** The one move staff can make from each column (the state machine in agentgate-core). Approval is not a move. */
const NEXT: Partial<Record<TicketStatus, { to: TicketStatus; action: string }>> = {
  NEW: { to: "ASSIGNED", action: "assign a technician" },
  ASSIGNED: { to: "IN_PROGRESS", action: "start work" },
  IN_PROGRESS: { to: "COMPLETION_REQUESTED", action: "request completion" },
};

const DRAG_TYPE = "application/x-agentgate-ticket";

export function BoardPage() {
  const technicians = useTechnicians();
  const [assigning, setAssigning] = useState<Ticket | null>(null);
  const [completing, setCompleting] = useState<Ticket | null>(null);
  /** The "Move to" list a dialog was opened from: focus goes back there when it closes. */
  const returnTo = useRef<HTMLElement | null>(null);
  const [dragging, setDragging] = useState<Ticket | null>(null);
  const start = useStart();
  const toast = useToast();

  /** Moving a card, by drag and drop or with its "Move to" list: the same action either way. */
  const move = (ticket: Ticket, to: TicketStatus, from?: HTMLElement) => {
    returnTo.current = from ?? null;
    if (NEXT[ticket.status]?.to !== to) return;
    if (to === "ASSIGNED") setAssigning(ticket);
    else if (to === "COMPLETION_REQUESTED") setCompleting(ticket);
    else
      start.mutate(ticket, {
        onSuccess: (t) => toast({ variant: "success", title: `Work started on ${t.number}` }),
        onError: (e) =>
          toast({ variant: "error", title: `Could not start ${ticket.number}`, description: describe(e) }),
      });
  };

  return (
    <div>
      <h1 className="text-xl font-semibold">Board</h1>
      <p className="muted mt-1 text-sm">
        Drag a card to the next column, or use its “Move to” list. Supervisors decide completion requests on
        the Approvals page.
      </p>
      <div className="mt-4 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {COLUMNS.map((status) => (
          <Column
            key={status}
            status={status}
            technicians={technicians.data ?? []}
            dragging={dragging}
            onDragStart={setDragging}
            onMove={move}
          />
        ))}
      </div>
      <AssignDialog
        ticket={assigning}
        technicians={technicians.data ?? []}
        onClose={() => setAssigning(null)}
        returnFocusTo={returnTo}
      />
      <RequestCompletionDialog
        ticket={completing}
        onClose={() => setCompleting(null)}
        returnFocusTo={returnTo}
      />
    </div>
  );
}

function Column({
  status,
  technicians,
  dragging,
  onDragStart,
  onMove,
}: {
  status: TicketStatus;
  technicians: Technician[];
  dragging: Ticket | null;
  onDragStart: (t: Ticket | null) => void;
  onMove: (t: Ticket, to: TicketStatus, from?: HTMLElement) => void;
}) {
  const tickets = useTickets(status);
  const headingId = useId();
  const accepts = dragging !== null && NEXT[dragging.status]?.to === status;
  const [over, setOver] = useState(false);

  const onDragOver = (event: DragEvent) => {
    if (!accepts) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = "move";
    setOver(true);
  };
  const onDrop = (event: DragEvent) => {
    event.preventDefault();
    setOver(false);
    if (dragging && accepts) onMove(dragging, status);
    onDragStart(null);
  };

  return (
    <section
      aria-labelledby={headingId}
      data-testid={`column-${status}`}
      onDragOver={onDragOver}
      onDragLeave={() => setOver(false)}
      onDrop={onDrop}
      className={`min-w-0 rounded-lg border p-3 ${
        over
          ? "border-sky-600 bg-sky-50 dark:border-sky-400 dark:bg-sky-950"
          : accepts
            ? "border-dashed border-sky-500 bg-zinc-50 dark:bg-zinc-900"
            : "border-zinc-200 bg-zinc-50 dark:border-zinc-800 dark:bg-zinc-900"
      }`}
    >
      <h2 id={headingId} className="flex items-center justify-between text-sm font-semibold">
        {STATUS_LABEL[status]}
        <span className="muted font-normal" data-testid="column-count">
          {tickets.data?.length ?? ""}
        </span>
      </h2>
      {tickets.isError && <p role="alert">Could not load: {describe(tickets.error)}</p>}
      <ul className="mt-3 space-y-2">
        {(tickets.data ?? []).map((t) => (
          <Card key={t.id} ticket={t} technicians={technicians} onDragStart={onDragStart} onMove={onMove} />
        ))}
      </ul>
    </section>
  );
}

function Card({
  ticket,
  technicians,
  onDragStart,
  onMove,
}: {
  ticket: Ticket;
  technicians: Technician[];
  onDragStart: (t: Ticket | null) => void;
  onMove: (t: Ticket, to: TicketStatus, from?: HTMLElement) => void;
}) {
  const open = useOpenTicket();
  const selectId = useId();
  const next = NEXT[ticket.status];
  const technician = technicians.find((x) => x.id === ticket.assignedTechnicianId);
  return (
    <li
      data-testid="board-card"
      draggable={next !== undefined}
      onDragStart={(event) => {
        event.dataTransfer.setData(DRAG_TYPE, ticket.id);
        event.dataTransfer.effectAllowed = "move";
        onDragStart(ticket);
      }}
      onDragEnd={() => onDragStart(null)}
      className="rounded-md border border-zinc-200 bg-white p-3 text-sm shadow-sm dark:border-zinc-700 dark:bg-zinc-950"
    >
      <div className="flex items-start gap-1.5">
        {next && <GripVertical aria-hidden="true" className="muted mt-0.5 size-4 shrink-0 cursor-grab" />}
        <button type="button" className="link min-w-0 text-left break-words" onClick={() => open(ticket.id)}>
          <span className="font-mono">{ticket.number}</span> {ticket.title}
        </button>
      </div>
      <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1">
        <PriorityLabel priority={ticket.priority} />
        {technician && <span className="muted text-xs">{technician.name}</span>}
        {ticket.createdBy.type === "AGENT" && <span className="muted text-xs">raised by an AI agent</span>}
      </div>
      {next ? (
        <div className="mt-2">
          <label htmlFor={selectId} className="sr-only">
            Move {ticket.number} to
          </label>
          <select
            id={selectId}
            className="field"
            value=""
            onChange={(e) =>
              e.target.value && onMove(ticket, e.target.value as TicketStatus, e.currentTarget)
            }
          >
            <option value="">Move to…</option>
            <option value={next.to}>
              {STATUS_LABEL[next.to]} ({next.action})
            </option>
          </select>
        </div>
      ) : (
        <p className="muted mt-2 text-xs">Waiting for a supervisor’s decision.</p>
      )}
    </li>
  );
}

function AssignDialog({
  ticket,
  technicians,
  onClose,
  returnFocusTo,
}: {
  ticket: Ticket | null;
  technicians: Technician[];
  onClose: () => void;
  returnFocusTo: RefObject<HTMLElement | null>;
}) {
  const [choice, setChoice] = useState<string>("");
  const [error, setError] = useState<string | null>(null);
  const assign = useAssign();
  const toast = useToast();
  const errorId = useId();

  const close = () => {
    setChoice("");
    setError(null);
    onClose();
  };
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ticket) return;
    if (!choice) {
      setError("Choose a technician.");
      return;
    }
    assign.mutate(
      { ticket, technicianId: choice },
      {
        onSuccess: (t) => {
          toast({
            variant: "success",
            title: `${t.number} assigned`,
            description: technicians.find((x) => x.id === choice)?.name,
          });
          close();
        },
        onError: (e) => setError(describe(e)),
      },
    );
  };

  return (
    <Modal
      open={ticket !== null}
      onOpenChange={(open) => !open && close()}
      title={ticket ? `Assign a technician to ${ticket.number}` : "Assign a technician"}
      returnFocusTo={returnFocusTo}
      description="Choose who does the work. Skills and region help you pick."
    >
      <form onSubmit={submit} noValidate>
        <fieldset aria-describedby={error ? errorId : undefined}>
          <legend className="text-sm font-medium">Technician</legend>
          <div className="mt-2 space-y-2">
            {technicians.map((t) => (
              <label
                key={t.id}
                className="flex cursor-pointer items-start gap-2 rounded-md border border-zinc-200 p-2 text-sm has-[:checked]:border-sky-600 dark:border-zinc-700 dark:has-[:checked]:border-sky-400"
              >
                <input
                  type="radio"
                  name="technician"
                  value={t.id}
                  checked={choice === t.id}
                  onChange={() => setChoice(t.id)}
                  className="mt-1"
                />
                <span>
                  <span className="font-medium">{t.name}</span>
                  <span className="muted block text-xs">
                    Skills: {t.skills.join(", ")} · Region: {t.region}
                  </span>
                </span>
              </label>
            ))}
          </div>
        </fieldset>
        {error && (
          <p id={errorId} role="alert" className="field-error">
            {error}
          </p>
        )}
        <div className="mt-4 flex justify-end gap-2">
          <button type="button" className="btn" onClick={close}>
            Cancel
          </button>
          <button type="submit" className="btn btn-primary" disabled={assign.isPending}>
            Assign
          </button>
        </div>
      </form>
    </Modal>
  );
}

function RequestCompletionDialog({
  ticket,
  onClose,
  returnFocusTo,
}: {
  ticket: Ticket | null;
  onClose: () => void;
  returnFocusTo: RefObject<HTMLElement | null>;
}) {
  const [note, setNote] = useState("");
  const [error, setError] = useState<string | null>(null);
  const request = useRequestCompletion();
  const toast = useToast();
  const noteId = useId();

  const close = () => {
    setNote("");
    setError(null);
    onClose();
  };
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!ticket) return;
    if (note.length > 1000) {
      setError("Keep the note to 1,000 characters or fewer.");
      return;
    }
    request.mutate(
      { ticket, note: note.trim() },
      {
        onSuccess: () => {
          toast({
            variant: "success",
            title: `Completion of ${ticket.number} requested`,
            description: "A supervisor decides.",
          });
          close();
        },
        onError: (e) => setError(describe(e)),
      },
    );
  };

  return (
    <Modal
      open={ticket !== null}
      onOpenChange={(open) => !open && close()}
      title={ticket ? `Request completion of ${ticket.number}` : "Request completion"}
      returnFocusTo={returnFocusTo}
      description="A supervisor reviews the work and approves or rejects it."
    >
      <form onSubmit={submit} noValidate>
        <label htmlFor={noteId} className="block text-sm font-medium">
          Note for the supervisor
        </label>
        <textarea
          id={noteId}
          className="field mt-1 min-h-24"
          value={note}
          onChange={(e) => setNote(e.target.value)}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${noteId}-error` : undefined}
        />
        {error && (
          <p id={`${noteId}-error`} role="alert" className="field-error">
            {error}
          </p>
        )}
        <div className="mt-4 flex justify-end gap-2">
          <button type="button" className="btn" onClick={close}>
            Cancel
          </button>
          <button type="submit" className="btn btn-primary" disabled={request.isPending}>
            Request completion
          </button>
        </div>
      </form>
    </Modal>
  );
}

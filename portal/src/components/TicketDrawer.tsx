import { When } from "./When";
import { Bot, User } from "lucide-react";
import { useSearchParams } from "react-router";
import { useComments, useHistory, usePeople, useTicket } from "../api/queries";
import { actionLabel, actorLabel, peopleById, STATUS_LABEL } from "../lib/labels";
import { useMe } from "../state/auth";
import { PriorityLabel, StatusChip } from "./Chips";
import { Modal } from "./Modal";

/**
 * One ticket: its text, status history and comments. Ticket text is user input: it is rendered as text (React escapes
 * it), never as HTML, whatever it contains.
 */
export function TicketDrawer() {
  const [params, setParams] = useSearchParams();
  const id = params.get("ticket");
  const me = useMe();
  const ticket = useTicket(id);
  const history = useHistory(id);
  const comments = useComments(id);
  const people = usePeople(me.role !== "REQUESTER");
  const names = peopleById(people.data);

  const close = () => {
    const next = new URLSearchParams(params);
    next.delete("ticket");
    setParams(next);
  };

  const t = ticket.data;
  return (
    <Modal
      open={id !== null}
      onOpenChange={(open) => !open && close()}
      title={t ? `Ticket ${t.number}` : "Ticket"}
      wide
    >
      {ticket.isPending && <p role="status">Loading the ticket…</p>}
      {ticket.isError && <p role="alert">This ticket could not be loaded.</p>}
      {t && (
        <div className="space-y-5">
          <div className="space-y-2">
            <p data-testid="ticket-title" className="text-base font-semibold break-words">
              {t.title}
            </p>
            <div className="flex flex-wrap items-center gap-2">
              <StatusChip status={t.status} />
              <PriorityLabel priority={t.priority} />
            </div>
            <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-sm">
              <dt className="muted">Site</dt>
              <dd className="break-words">{t.siteAddress}</dd>
              <dt className="muted">Raised</dt>
              <dd>
                <When iso={t.createdAt} />
                {t.createdBy.type === "AGENT"
                  ? ` by AI agent (client: ${t.createdBy.clientId ?? "unknown"})`
                  : ""}
              </dd>
            </dl>
            {t.description && (
              <p data-testid="ticket-description" className="text-sm break-words whitespace-pre-wrap">
                {t.description}
              </p>
            )}
          </div>

          <section aria-labelledby="history-heading">
            <h2 id="history-heading" className="text-sm font-semibold">
              History
            </h2>
            <ol className="mt-2 space-y-1.5 text-sm" data-testid="history">
              {(history.data ?? []).map((step, i) => {
                const Icon = step.actorType === "AGENT" ? Bot : User;
                return (
                  <li key={`${step.at}-${i}`} className="flex flex-wrap items-center gap-x-2">
                    <Icon aria-hidden="true" className="size-4 shrink-0" />
                    <span>
                      {actionLabel(step.action)} → {STATUS_LABEL[step.status]}
                    </span>
                    <span className="muted">
                      {step.actorType === "AGENT" ? "by an AI agent" : "by a person"}, <When iso={step.at} />
                    </span>
                  </li>
                );
              })}
            </ol>
          </section>

          <section aria-labelledby="comments-heading">
            <h2 id="comments-heading" className="text-sm font-semibold">
              Comments
            </h2>
            {comments.data?.length === 0 && <p className="muted mt-1 text-sm">No comments.</p>}
            <ul className="mt-2 space-y-2 text-sm">
              {(comments.data ?? []).map((c) => (
                <li key={c.id} className="rounded-md bg-zinc-50 p-2 dark:bg-zinc-800">
                  <p className="muted text-xs">
                    {actorLabel(c.author, names)}, <When iso={c.createdAt} />
                  </p>
                  <p className="break-words whitespace-pre-wrap">{c.body}</p>
                </li>
              ))}
            </ul>
          </section>
        </div>
      )}
    </Modal>
  );
}

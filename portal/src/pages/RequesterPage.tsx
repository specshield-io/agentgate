import { When } from "../components/When";
import { useId, useRef, useState, type FormEvent } from "react";
import { describe, type Priority } from "../api/client";
import { useCreateTicket, useTickets, type NewRequest } from "../api/queries";
import { StatusChip } from "../components/Chips";
import { useOpenTicket } from "../lib/useOpenTicket";
import { PRIORITIES } from "../lib/labels";
import { validate, type Errors, type Field } from "../lib/validation";
import { useToast } from "../state/toast";

export function RequesterPage() {
  return (
    <div className="grid gap-8 lg:grid-cols-[minmax(0,28rem)_minmax(0,1fr)]">
      <NewRequestForm />
      <MyTickets />
    </div>
  );
}

const EMPTY: NewRequest = { title: "", description: "", priority: "" as Priority, siteAddress: "" };

function NewRequestForm() {
  const [values, setValues] = useState<NewRequest>(EMPTY);
  const [errors, setErrors] = useState<Errors>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const create = useCreateTicket();
  const toast = useToast();
  const titleRef = useRef<HTMLInputElement>(null);
  const descriptionRef = useRef<HTMLTextAreaElement>(null);
  const priorityRef = useRef<HTMLSelectElement>(null);
  const siteRef = useRef<HTMLInputElement>(null);
  const ids = { title: useId(), description: useId(), priority: useId(), siteAddress: useId() };

  const set = (field: Field) => (value: string) => setValues((v) => ({ ...v, [field]: value }));

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setServerError(null);
    const found = validate(values);
    setErrors(found);
    const first = (["title", "description", "priority", "siteAddress"] as Field[]).find((f) => found[f]);
    if (first) {
      const target = {
        title: titleRef,
        description: descriptionRef,
        priority: priorityRef,
        siteAddress: siteRef,
      }[first];
      target.current?.focus();
      return;
    }
    create.mutate(
      { ...values, title: values.title.trim(), siteAddress: values.siteAddress.trim() },
      {
        onSuccess: (ticket) => {
          toast({ variant: "success", title: `Request ${ticket.number} raised`, description: ticket.title });
          setValues(EMPTY);
          setErrors({});
        },
        onError: (e) => setServerError(describe(e)),
      },
    );
  };

  const fieldProps = (field: Field) => ({
    id: ids[field],
    "aria-invalid": errors[field] ? true : undefined,
    "aria-describedby": errors[field] ? `${ids[field]}-error` : undefined,
  });
  const error = (field: Field) =>
    errors[field] && (
      <p id={`${ids[field]}-error`} className="field-error">
        {errors[field]}
      </p>
    );

  return (
    <section aria-labelledby="new-request-heading" className="card h-fit">
      <h1 id="new-request-heading" className="text-xl font-semibold">
        New request
      </h1>
      <p className="muted mt-1 text-sm">Tell us what needs fixing. Fields marked * are required.</p>
      <form noValidate onSubmit={submit} className="mt-4 space-y-4">
        <div>
          <label htmlFor={ids.title} className="block text-sm font-medium">
            Title *
          </label>
          <input
            ref={titleRef}
            {...fieldProps("title")}
            className="field mt-1"
            value={values.title}
            onChange={(e) => set("title")(e.target.value)}
            autoComplete="off"
            maxLength={200}
          />
          {error("title")}
        </div>
        <div>
          <label htmlFor={ids.description} className="block text-sm font-medium">
            Description
          </label>
          <textarea
            ref={descriptionRef}
            {...fieldProps("description")}
            className="field mt-1 min-h-28"
            value={values.description}
            onChange={(e) => set("description")(e.target.value)}
          />
          {error("description")}
        </div>
        <div>
          <label htmlFor={ids.priority} className="block text-sm font-medium">
            Priority *
          </label>
          <select
            ref={priorityRef}
            {...fieldProps("priority")}
            className="field mt-1"
            value={values.priority}
            onChange={(e) => set("priority")(e.target.value)}
          >
            <option value="">Choose…</option>
            {PRIORITIES.map((p) => (
              <option key={p} value={p}>
                {p[0] + p.slice(1).toLowerCase()}
              </option>
            ))}
          </select>
          {error("priority")}
        </div>
        <div>
          <label htmlFor={ids.siteAddress} className="block text-sm font-medium">
            Site address *
          </label>
          <input
            ref={siteRef}
            {...fieldProps("siteAddress")}
            className="field mt-1"
            value={values.siteAddress}
            onChange={(e) => set("siteAddress")(e.target.value)}
            autoComplete="street-address"
          />
          {error("siteAddress")}
        </div>
        {serverError && (
          <p role="alert" className="field-error">
            {serverError}
          </p>
        )}
        <button type="submit" className="btn btn-primary" disabled={create.isPending}>
          {create.isPending ? "Sending…" : "Raise request"}
        </button>
      </form>
    </section>
  );
}

function MyTickets() {
  const tickets = useTickets(null);
  const open = useOpenTicket();
  return (
    <section aria-labelledby="my-tickets-heading">
      <h2 id="my-tickets-heading" className="text-xl font-semibold">
        My tickets
      </h2>
      {tickets.isPending && (
        <p role="status" className="mt-3">
          Loading your tickets…
        </p>
      )}
      {tickets.isError && (
        <p role="alert" className="mt-3">
          Your tickets could not be loaded: {describe(tickets.error)}
        </p>
      )}
      {tickets.data?.length === 0 && <p className="muted mt-3">You have not raised any tickets yet.</p>}
      <ul className="mt-3 divide-y divide-zinc-200 rounded-lg border border-zinc-200 dark:divide-zinc-800 dark:border-zinc-800">
        {(tickets.data ?? []).map((t) => (
          <li
            key={t.id}
            data-testid="my-ticket"
            className="flex flex-wrap items-center justify-between gap-2 p-3"
          >
            <div className="min-w-0">
              <button
                type="button"
                className="link text-left break-words"
                onClick={() => open(t.id)}
                aria-label={`${t.number}: ${t.title}`}
              >
                <span className="font-mono text-sm">{t.number}</span> {t.title}
              </button>
              <p className="muted text-xs">
                Raised <When iso={t.createdAt} />
              </p>
            </div>
            <StatusChip status={t.status} />
          </li>
        ))}
      </ul>
    </section>
  );
}

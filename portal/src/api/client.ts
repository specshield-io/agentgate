import createClient from "openapi-fetch";
import { accessToken } from "../auth/oidc";
import type { components, paths } from "./schema";

/** API types with every field present (springdoc does not mark them required; the API always sends them). */
type Schema<K extends keyof components["schemas"]> = Required<components["schemas"][K]>;
export type Ticket = Schema<"TicketResponse">;
export type TicketStatus = Ticket["status"];
export type Priority = Ticket["priority"];
export type Actor = Schema<"ActorResponse">;
export type Approval = Omit<Schema<"ApprovalResponse">, "requestedBy" | "decidedBy"> & {
  requestedBy: Actor;
  decidedBy: Actor | null;
};
export type AuditEvent = Omit<Schema<"AuditEventResponse">, "actor"> & { actor: Actor };
export type AuditPage = Omit<Schema<"AuditPageResponse">, "items"> & { items: AuditEvent[] };
export type StatusChange = Schema<"StatusChangeResponse">;
export type Comment = Omit<Schema<"CommentResponse">, "author"> & { author: Actor };
export type Me = Schema<"MeResponse">;
export type Role = Me["role"];
export type Person = Schema<"PersonResponse">;
export type Technician = Schema<"TechnicianResponse">;
export type AgentCall = Omit<Schema<"AgentCallResponse">, "argsRedacted"> & {
  argsRedacted: Record<string, unknown>;
};
export type AgentCallPage = Omit<Schema<"AgentCallPageResponse">, "items"> & { items: AgentCall[] };
export type AgentAccess = Schema<"AgentAccessResponse">;
export type Meta = Schema<"MetaResponse">;

export const api = createClient<paths>({
  baseUrl: typeof window === "undefined" ? "http://localhost" : window.location.origin,
  // Looked up per request rather than captured once, so instrumentation (MSW in tests) is always honoured.
  fetch: (request) => globalThis.fetch(request),
});

api.use({
  async onRequest({ request }) {
    const token = await accessToken();
    if (token) request.headers.set("Authorization", `Bearer ${token}`);
    return request;
  },
});

/** An HTTP error answer from the API (problem+json), as opposed to the API being unreachable. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly type: string | undefined,
    readonly title: string,
    readonly detail: string | undefined,
  ) {
    super(detail ?? title);
    this.name = "ApiError";
  }
}

interface Problem {
  type?: string;
  title?: string;
  detail?: string;
}

/** Returns the data of a successful answer, or throws {@link ApiError}. */
export async function unwrap<T>(
  call: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<NonNullable<T>> {
  const { data, error, response } = await call;
  if (response.ok && data !== undefined && data !== null) {
    return data as NonNullable<T>;
  }
  const problem = (error ?? {}) as Problem;
  throw new ApiError(
    response.status,
    problem.type,
    problem.title ?? response.statusText ?? "Request failed",
    problem.detail,
  );
}

/** A message for people: the problem's detail when the API sent one. */
export function describe(error: unknown): string {
  if (error instanceof ApiError) return error.detail ?? error.title;
  if (error instanceof TypeError) return "The API could not be reached.";
  return error instanceof Error ? error.message : "Something went wrong.";
}

/**
 * A fresh Idempotency-Key. Built from crypto.getRandomValues, which works on any origin; crypto.randomUUID exists only in
 * secure contexts.
 */
export function newIdempotencyKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return `portal-${Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("")}`;
}

/** Downloads a CSV with the bearer token (a plain link cannot send it) and saves it under `filename`. */
export async function downloadCsv(path: string, filename: string): Promise<void> {
  const token = await accessToken();
  const response = await globalThis.fetch(new URL(path, api_base()).toString(), {
    headers: token ? { Authorization: `Bearer ${token}`, Accept: "text/csv" } : { Accept: "text/csv" },
  });
  if (!response.ok)
    throw new ApiError(response.status, undefined, response.statusText || "Export failed", undefined);
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.append(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

function api_base(): string {
  return typeof window === "undefined" ? "http://localhost" : window.location.origin;
}

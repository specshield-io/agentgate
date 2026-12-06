import type { Actor, Person, Priority, Role, TicketStatus } from "../api/client";
import { titleCase } from "./format";

export const STATUS_LABEL: Record<TicketStatus, string> = {
  NEW: "New",
  ASSIGNED: "Assigned",
  IN_PROGRESS: "In progress",
  COMPLETION_REQUESTED: "Completion requested",
  CLOSED: "Closed",
  CANCELLED: "Cancelled",
};

export const PRIORITIES: Priority[] = ["LOW", "MEDIUM", "HIGH", "URGENT"];

export const ROLE_LABEL: Record<Role, string> = {
  REQUESTER: "Requester",
  STAFF: "Staff",
  SUPERVISOR: "Supervisor",
};

export function actionLabel(action: string): string {
  return titleCase(action);
}

/**
 * Who did something, for people to read: "AI agent (client: claude-playground)" or "Staff: Sam Staff (Cedar)".
 * Without the list of people (requesters do not get it) a person is "A person".
 */
export function actorLabel(actor: Actor | null | undefined, people?: Map<string, Person>): string {
  if (!actor) return "";
  if (actor.type === "AGENT") return `AI agent (client: ${actor.clientId ?? "unknown"})`;
  const person = people?.get(actor.userId);
  return person ? `${ROLE_LABEL[person.role]}: ${person.displayName}` : "A person";
}

export function peopleById(people: Person[] | undefined): Map<string, Person> {
  return new Map((people ?? []).map((p) => [p.id, p]));
}

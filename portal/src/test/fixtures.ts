import type { AgentCall, Approval, AuditEvent, Me, Person, Technician, Ticket } from "../api/client";

/** Synthetic test data only. */
export const TENANT = "11111111-1111-4111-8111-111111111111";
export const REQUESTER_ID = "22222222-2222-4222-8222-222222222222";
export const STAFF_ID = "33333333-3333-4333-8333-333333333333";
export const SUPERVISOR_ID = "44444444-4444-4444-8444-444444444444";

const me = (userId: string, displayName: string, role: Me["role"]): Me => ({
  userId,
  displayName,
  role,
  tenantId: TENANT,
  tenantName: "Cedar Ridge Home Services (demo)",
  actorType: "HUMAN",
  clientId: "agentgate-portal",
});
export const REQUESTER = me(REQUESTER_ID, "Riley Requester (Cedar)", "REQUESTER");
export const STAFF = me(STAFF_ID, "Sam Staff (Cedar)", "STAFF");
export const SUPERVISOR = me(SUPERVISOR_ID, "Pat Supervisor (Cedar)", "SUPERVISOR");

export const PEOPLE: Person[] = [
  { id: REQUESTER_ID, displayName: "Riley Requester (Cedar)", role: "REQUESTER" },
  { id: STAFF_ID, displayName: "Sam Staff (Cedar)", role: "STAFF" },
  { id: SUPERVISOR_ID, displayName: "Pat Supervisor (Cedar)", role: "SUPERVISOR" },
];

export const TECHNICIANS: Technician[] = [
  {
    id: "aaaaaaaa-0000-4000-8000-000000000001",
    name: "Synthetic Technician A (Cedar)",
    skills: ["hvac"],
    region: "north",
  },
  {
    id: "aaaaaaaa-0000-4000-8000-000000000002",
    name: "Synthetic Technician B (Cedar)",
    skills: ["plumbing"],
    region: "south",
  },
];

let seq = 0;
export function ticket(overrides: Partial<Ticket> = {}): Ticket {
  seq += 1;
  return {
    id: `bbbbbbbb-0000-4000-8000-${String(seq).padStart(12, "0")}`,
    number: `FS-${1000 + seq}`,
    title: "Kitchen sink draining slowly",
    description: "Synthetic demo ticket.",
    priority: "MEDIUM",
    status: "NEW",
    siteAddress: "100 Example Avenue, Demo City, ZZ 00000",
    requesterId: REQUESTER_ID,
    assignedTechnicianId: null as unknown as string,
    version: 0,
    createdAt: "2026-12-01T10:00:00Z",
    updatedAt: "2026-12-01T10:00:00Z",
    createdBy: { type: "HUMAN", userId: REQUESTER_ID, clientId: "agentgate-portal" },
    ...overrides,
  };
}

export function approval(t: Ticket, overrides: Partial<Approval> = {}): Approval {
  return {
    id: `cccccccc-0000-4000-8000-${t.id.slice(-12)}`,
    ticketId: t.id,
    requestedBy: { type: "AGENT", userId: STAFF_ID, clientId: "claude-playground" },
    requestedAt: "2026-12-02T10:00:00Z",
    note: "Replaced the trap. Synthetic note.",
    decision: "PENDING",
    decidedBy: null,
    decidedAt: null as unknown as string,
    reason: null as unknown as string,
    ...overrides,
  };
}

export function auditEvent(overrides: Partial<AuditEvent> = {}): AuditEvent {
  return {
    actor: { type: "HUMAN", userId: STAFF_ID, clientId: "agentgate-portal" },
    action: "TICKET_ASSIGNED",
    ticketId: "bbbbbbbb-0000-4000-8000-000000000001",
    before: "status=NEW",
    after: "status=ASSIGNED, technician=aaaaaaaa-0000-4000-8000-000000000001",
    correlationId: "test",
    at: "2026-12-01T11:00:00Z",
    ...overrides,
  };
}

export function agentCall(overrides: Partial<AgentCall> = {}): AgentCall {
  return {
    at: "2026-12-03T09:00:00Z",
    clientId: "claude-playground",
    subject: STAFF_ID,
    tool: "search_tickets",
    argsSha256: "a".repeat(64),
    argsRedacted: { query: "[text: 6 chars]" },
    resultStatus: "ok",
    latencyMs: 12,
    correlationId: "corr-1",
    ...overrides,
  };
}

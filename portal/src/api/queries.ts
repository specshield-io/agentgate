import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  api,
  newIdempotencyKey,
  unwrap,
  type AgentAccess,
  type AgentCallPage,
  type Approval,
  type AuditPage,
  type Comment,
  type Me,
  type Meta,
  type Person,
  type Priority,
  type StatusChange,
  type Technician,
  type Ticket,
  type TicketStatus,
} from "./client";

/** Query keys: one place, so mutations invalidate exactly what they change. */
export const keys = {
  meta: ["meta"] as const,
  me: ["me"] as const,
  tickets: ["tickets"] as const,
  ticketList: (status: TicketStatus | null) => ["tickets", "list", status ?? "all"] as const,
  ticket: (id: string) => ["tickets", "one", id] as const,
  history: (id: string) => ["tickets", "history", id] as const,
  comments: (id: string) => ["tickets", "comments", id] as const,
  people: ["people"] as const,
  technicians: ["technicians"] as const,
  approvals: ["approvals"] as const,
  audit: (actorType: string, page: number, ticketId: string | null) =>
    ["audit", actorType, page, ticketId] as const,
  agentActivity: (page: number) => ["agent-activity", page] as const,
  agentAccess: ["agent-access"] as const,
};

export function useMeta() {
  return useQuery({
    queryKey: keys.meta,
    queryFn: () => unwrap(api.GET("/api/v1/meta")) as Promise<Meta>,
    staleTime: 300_000,
  });
}

export function fetchMe(): Promise<Me> {
  return unwrap(api.GET("/api/v1/me")) as Promise<Me>;
}

/** Tickets the caller may see (requesters: their own), newest first, optionally one status. */
export function useTickets(status: TicketStatus | null, size = 50) {
  return useQuery({
    queryKey: keys.ticketList(status),
    queryFn: async () => {
      const page = await unwrap(
        api.GET("/api/v1/tickets", { params: { query: { size, ...(status ? { status } : {}) } } }),
      );
      return (page.items ?? []) as Ticket[];
    },
  });
}

export function useTicket(id: string | null) {
  return useQuery({
    queryKey: keys.ticket(id ?? ""),
    queryFn: () =>
      unwrap(api.GET("/api/v1/tickets/{id}", { params: { path: { id: id ?? "" } } })) as Promise<Ticket>,
    enabled: id !== null,
  });
}

export function useHistory(id: string | null) {
  return useQuery({
    queryKey: keys.history(id ?? ""),
    queryFn: () =>
      unwrap(api.GET("/api/v1/tickets/{id}/history", { params: { path: { id: id ?? "" } } })) as Promise<
        StatusChange[]
      >,
    enabled: id !== null,
  });
}

export function useComments(id: string | null) {
  return useQuery({
    queryKey: keys.comments(id ?? ""),
    queryFn: () =>
      unwrap(api.GET("/api/v1/tickets/{id}/comments", { params: { path: { id: id ?? "" } } })) as Promise<
        Comment[]
      >,
    enabled: id !== null,
  });
}

export function usePeople(enabled = true) {
  return useQuery({
    queryKey: keys.people,
    queryFn: () => unwrap(api.GET("/api/v1/people")) as Promise<Person[]>,
    staleTime: 300_000,
    enabled,
  });
}

export function useTechnicians(enabled = true) {
  return useQuery({
    queryKey: keys.technicians,
    queryFn: () => unwrap(api.GET("/api/v1/technicians")) as Promise<Technician[]>,
    staleTime: 300_000,
    enabled,
  });
}

export function usePendingApprovals() {
  return useQuery({
    queryKey: keys.approvals,
    queryFn: () =>
      unwrap(api.GET("/api/v1/approvals", { params: { query: { status: "PENDING" } } })) as Promise<
        Approval[]
      >,
    refetchInterval: 10_000,
  });
}

export function useAudit(actorType: "ALL" | "HUMAN" | "AGENT", page: number, ticketId: string | null = null) {
  return useQuery({
    queryKey: keys.audit(actorType, page, ticketId),
    queryFn: () =>
      unwrap(
        api.GET("/api/v1/audit", {
          params: {
            query: {
              page,
              size: 20,
              ...(actorType === "ALL" ? {} : { actorType }),
              ...(ticketId ? { ticketId } : {}),
            },
          },
        }),
      ) as Promise<AuditPage>,
    placeholderData: (previous) => previous,
  });
}

/** The agent tool-call log, polled every 2 seconds while the page is open (a live feed). */
export function useAgentActivity(page: number, live: boolean) {
  return useQuery({
    queryKey: keys.agentActivity(page),
    queryFn: () =>
      unwrap(
        api.GET("/api/v1/agent-activity", { params: { query: { page, size: 20 } } }),
      ) as Promise<AgentCallPage>,
    refetchInterval: live ? 2_000 : false,
    placeholderData: (previous) => previous,
  });
}

export function useAgentAccess() {
  return useQuery({
    queryKey: keys.agentAccess,
    queryFn: () => unwrap(api.GET("/api/v1/settings/agent-access")) as Promise<AgentAccess>,
  });
}

export interface NewRequest {
  title: string;
  description: string;
  priority: Priority;
  siteAddress: string;
}

export function useCreateTicket() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: NewRequest) =>
      unwrap(
        api.POST("/api/v1/tickets", {
          params: { header: { "Idempotency-Key": newIdempotencyKey() } },
          body: input,
        }),
      ) as Promise<Ticket>,
    onSuccess: () => client.invalidateQueries({ queryKey: keys.tickets }),
  });
}

export function useAssign() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (v: { ticket: Ticket; technicianId: string }) =>
      unwrap(
        api.POST("/api/v1/tickets/{id}/assign", {
          params: { path: { id: v.ticket.id } },
          body: { technicianId: v.technicianId, version: v.ticket.version },
        }),
      ) as Promise<Ticket>,
    onSettled: () => client.invalidateQueries({ queryKey: keys.tickets }),
  });
}

export function useStart() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (ticket: Ticket) =>
      unwrap(
        api.POST("/api/v1/tickets/{id}/start", {
          params: { path: { id: ticket.id } },
          body: { version: ticket.version },
        }),
      ) as Promise<Ticket>,
    onSettled: () => client.invalidateQueries({ queryKey: keys.tickets }),
  });
}

export function useRequestCompletion() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (v: { ticket: Ticket; note: string }) =>
      unwrap(
        api.POST("/api/v1/tickets/{id}/request-completion", {
          params: { path: { id: v.ticket.id } },
          body: { note: v.note, version: v.ticket.version },
        }),
      ) as Promise<Approval>,
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.tickets });
      void client.invalidateQueries({ queryKey: keys.approvals });
    },
  });
}

export function useDecide() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (v: { approval: Approval; approve: boolean; reason?: string }) =>
      (v.approve
        ? unwrap(api.POST("/api/v1/approvals/{id}/approve", { params: { path: { id: v.approval.id } } }))
        : unwrap(
            api.POST("/api/v1/approvals/{id}/reject", {
              params: { path: { id: v.approval.id } },
              body: { reason: v.reason ?? "" },
            }),
          )) as Promise<Approval>,
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.approvals });
      void client.invalidateQueries({ queryKey: keys.tickets });
      void client.invalidateQueries({ queryKey: ["audit"] });
    },
  });
}

export function useSetAgentAccess() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (enabled: boolean) =>
      unwrap(api.PUT("/api/v1/settings/agent-access", { body: { enabled } })) as Promise<AgentAccess>,
    onSuccess: (data) => client.setQueryData(keys.agentAccess, data),
  });
}

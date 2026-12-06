import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import type { Ticket } from "../api/client";
import { STAFF, TECHNICIANS, ticket } from "../test/fixtures";
import { nth } from "../test/nth";
import { renderAs } from "../test/render";
import { server } from "../test/server";
import { BoardPage } from "./BoardPage";

function boardApi(initial: Ticket[]) {
  const tickets = [...initial];
  const assigned: unknown[] = [];
  server.use(
    http.get("*/api/v1/tickets", ({ request }) => {
      const status = new URL(request.url).searchParams.get("status");
      const items = tickets.filter((t) => !status || t.status === status);
      return HttpResponse.json({ items, page: 0, size: 50, totalItems: items.length, totalPages: 1 });
    }),
    http.post("*/api/v1/tickets/:id/assign", async ({ params, request }) => {
      const body = (await request.json()) as { technicianId: string; version: number };
      assigned.push(body);
      const i = tickets.findIndex((t) => t.id === params.id);
      tickets[i] = {
        ...nth(tickets, i),
        status: "ASSIGNED",
        assignedTechnicianId: body.technicianId,
        version: 1,
      };
      return HttpResponse.json(tickets[i]);
    }),
  );
  return { assigned };
}

describe("AG-F02 staff board: assigning a technician", () => {
  it("moves the card from New to Assigned through the assign dialog (keyboard alternative to dragging)", async () => {
    const t = ticket({ number: "FS-3001", title: "Breaker trips when dryer runs" });
    const { assigned } = boardApi([t]);
    const user = userEvent.setup();
    renderAs(STAFF, <BoardPage />);

    const newColumn = screen.getByRole("region", { name: /^New/ });
    await within(newColumn).findByText("Breaker trips when dryer runs");
    await user.selectOptions(within(newColumn).getByLabelText("Move FS-3001 to"), "ASSIGNED");

    const dialog = await screen.findByRole("dialog", { name: "Assign a technician to FS-3001" });
    expect(within(dialog).getByText("Skills: hvac · Region: north")).toBeInTheDocument();
    expect(within(dialog).getByText("Skills: plumbing · Region: south")).toBeInTheDocument();
    await user.click(within(dialog).getByRole("button", { name: "Assign" }));
    expect(within(dialog).getByRole("alert")).toHaveTextContent("Choose a technician.");
    expect(assigned).toHaveLength(0);

    await user.click(within(dialog).getByRole("radio", { name: /Synthetic Technician B/ }));
    await user.click(within(dialog).getByRole("button", { name: "Assign" }));

    await waitFor(() => expect(assigned).toEqual([{ technicianId: nth(TECHNICIANS, 1).id, version: 0 }]));
    const assignedColumn = screen.getByRole("region", { name: /^Assigned/ });
    expect(await within(assignedColumn).findByText("Breaker trips when dryer runs")).toBeInTheDocument();
    expect(within(assignedColumn).getByText("Synthetic Technician B (Cedar)")).toBeInTheDocument();
    await waitFor(() =>
      expect(within(newColumn).queryByText("Breaker trips when dryer runs")).not.toBeInTheDocument(),
    );
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("offers only the next step in each column, and none once completion is requested", async () => {
    boardApi([
      ticket({ number: "FS-3002", status: "ASSIGNED" }),
      ticket({ number: "FS-3003", status: "COMPLETION_REQUESTED" }),
    ]);
    renderAs(STAFF, <BoardPage />);
    const select = await screen.findByLabelText("Move FS-3002 to");
    expect(
      within(select)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["Move to…", "In progress (start work)"]);
    const waiting = screen.getByRole("region", { name: /^Completion requested/ });
    expect(await within(waiting).findByText("Waiting for a supervisor’s decision.")).toBeInTheDocument();
    expect(screen.queryByLabelText("Move FS-3003 to")).not.toBeInTheDocument();
  });

  it("returns focus to the card's Move to list when the dialog is cancelled (keyboard users keep their place)", async () => {
    boardApi([ticket({ number: "FS-3004" })]);
    const user = userEvent.setup();
    renderAs(STAFF, <BoardPage />);
    const select = await screen.findByLabelText("Move FS-3004 to");
    await user.selectOptions(select, "ASSIGNED");
    await screen.findByRole("dialog", { name: "Assign a technician to FS-3004" });
    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(select).toHaveFocus();
  });
});

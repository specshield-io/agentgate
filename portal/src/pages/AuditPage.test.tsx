import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { auditEvent, STAFF_ID, SUPERVISOR } from "../test/fixtures";
import { nth } from "../test/nth";
import { renderAs } from "../test/render";
import { server } from "../test/server";
import { AuditPage } from "./AuditPage";

describe("AG-F04 audit log filter", () => {
  it("shows everyone, then only people (HUMAN), then only AI agents (AGENT)", async () => {
    const human = auditEvent({ action: "TICKET_ASSIGNED" });
    const agent = auditEvent({
      action: "TICKET_CREATED",
      actor: { type: "AGENT", userId: STAFF_ID, clientId: "claude-playground" },
      before: null as unknown as string,
      after: "status=NEW",
    });
    const asked: (string | null)[] = [];
    server.use(
      http.get("*/api/v1/audit", ({ request }) => {
        const actorType = new URL(request.url).searchParams.get("actorType");
        asked.push(actorType);
        const items = [human, agent].filter((e) => !actorType || e.actor.type === actorType);
        return HttpResponse.json({ items, page: 0, size: 20, totalItems: items.length, totalPages: 1 });
      }),
    );
    const user = userEvent.setup();
    renderAs(SUPERVISOR, <AuditPage />);

    await waitFor(() => expect(screen.getAllByTestId("audit-row")).toHaveLength(2));
    expect(screen.getByRole("radio", { name: "Everyone" })).toBeChecked();

    await user.click(screen.getByRole("radio", { name: "People (HUMAN)" }));
    await waitFor(() =>
      expect(screen.getAllByTestId("audit-row").map((r) => r.dataset.actorType)).toEqual(["HUMAN"]),
    );
    expect(screen.getByText("Staff: Sam Staff (Cedar)")).toBeInTheDocument();

    await user.click(screen.getByRole("radio", { name: "AI agents (AGENT)" }));
    await waitFor(() =>
      expect(screen.getAllByTestId("audit-row").map((r) => r.dataset.actorType)).toEqual(["AGENT"]),
    );
    expect(screen.getByText("AI agent (client: claude-playground)")).toBeInTheDocument();
    expect(asked).toEqual([null, "HUMAN", "AGENT"]);
  });

  it("exports the filtered trail as CSV with the bearer token", async () => {
    server.use(
      http.get("*/api/v1/audit", () =>
        HttpResponse.json({ items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 }),
      ),
    );
    const exported: { url: string; auth: string | null }[] = [];
    server.use(
      http.get("*/api/v1/audit/export.csv", ({ request }) => {
        exported.push({ url: request.url, auth: request.headers.get("Authorization") });
        return new HttpResponse("at,action\r\n", { headers: { "Content-Type": "text/csv" } });
      }),
    );
    URL.createObjectURL = () => "blob:test";
    URL.revokeObjectURL = () => undefined;
    // jsdom cannot follow a download link; the request is what this test is about.
    HTMLAnchorElement.prototype.click = () => undefined;
    const user = userEvent.setup();
    renderAs(SUPERVISOR, <AuditPage />);
    await user.click(screen.getByRole("radio", { name: "AI agents (AGENT)" }));
    await user.click(screen.getByRole("button", { name: "Export CSV" }));
    await waitFor(() => expect(exported).toHaveLength(1));
    expect(nth(exported, 0).url).toMatch(/\/api\/v1\/audit\/export\.csv\?actorType=AGENT$/);
    expect(nth(exported, 0).auth).toBe("Bearer test-token");
  });
});

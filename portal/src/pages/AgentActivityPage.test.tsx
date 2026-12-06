import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { agentCall, SUPERVISOR, SUPERVISOR_ID } from "../test/fixtures";
import { nth } from "../test/nth";
import { renderAs } from "../test/render";
import { server } from "../test/server";
import { AgentActivityPage } from "./AgentActivityPage";

function api() {
  let enabled = true;
  const puts: unknown[] = [];
  server.use(
    http.get("*/api/v1/settings/agent-access", () =>
      HttpResponse.json({ enabled, updatedAt: null, updatedBy: null }),
    ),
    http.put("*/api/v1/settings/agent-access", async ({ request }) => {
      const body = (await request.json()) as { enabled: boolean };
      puts.push(body);
      enabled = body.enabled;
      return HttpResponse.json({ enabled, updatedAt: "2026-12-06T12:00:00Z", updatedBy: SUPERVISOR_ID });
    }),
    http.get("*/api/v1/agent-activity", () =>
      HttpResponse.json({
        items: [agentCall(), agentCall({ tool: "assign_technician", resultStatus: "disabled" })],
        page: 0,
        size: 20,
        totalItems: 2,
        totalPages: 1,
      }),
    ),
  );
  return { puts };
}

describe("AG-F05 kill switch", () => {
  it("asks for confirmation before switching agents off; Cancel changes nothing", async () => {
    const { puts } = api();
    const user = userEvent.setup();
    renderAs(SUPERVISOR, <AgentActivityPage />);
    const toggle = await screen.findByRole("switch", { name: "Allow AI agents" });
    await waitFor(() => expect(toggle).toBeChecked());

    await user.click(toggle);
    const confirm = await screen.findByRole("alertdialog", { name: "Turn AI agent access off?" });
    expect(puts).toHaveLength(0);
    await user.click(within(confirm).getByRole("button", { name: "Cancel" }));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(toggle).toBeChecked();
    expect(puts).toHaveLength(0);

    await user.click(toggle);
    await user.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Turn off" }),
    );
    await waitFor(() => expect(puts).toEqual([{ enabled: false }]));
    await waitFor(() => expect(toggle).not.toBeChecked());
    expect(screen.getByTestId("agent-access-state")).toHaveTextContent("Off");
    expect(screen.getByText(/by Pat Supervisor/)).toBeInTheDocument();
  });

  it("lists agent tool calls with client, user, tool, result and redacted arguments", async () => {
    api();
    renderAs(SUPERVISOR, <AgentActivityPage />);
    const rows = await screen.findAllByTestId("agent-call");
    expect(rows).toHaveLength(2);
    expect(rows[0]).toHaveTextContent("claude-playground");
    expect(rows[0]).toHaveTextContent("Sam Staff (Cedar)");
    expect(rows[0]).toHaveTextContent('{"query":"[text: 6 chars]"}');
    expect(within(nth(rows, 1)).getByTestId("agent-call-result")).toHaveTextContent("disabled");
    expect(screen.getByText("Live")).toBeInTheDocument();
  });
});

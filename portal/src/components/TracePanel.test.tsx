import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { toTrace, toTraceEvent, type TraceEvent } from "../lib/playground";
import recorded from "../test/recorded/playground-task1.json";
import { TracePanel } from "./TracePanel";

/** The stream the backend sends for canned task 1 (PlaygroundIT checks the backend produces exactly this). */
const EVENTS = (recorded as { event: string; data: unknown }[])
  .map((e) => toTraceEvent(e.event, JSON.stringify(e.data)))
  .filter((e): e is TraceEvent => e !== null);

describe("AG-P05 trace panel", () => {
  it("renders mcp_tool_use and mcp_tool_result blocks in order, then the answer, tokens and the estimate", () => {
    render(<TracePanel trace={toTrace(EVENTS)} running={false} />);

    const steps = within(screen.getByRole("list", { name: "Tool calls and results" })).getAllByRole(
      "listitem",
    );
    expect(steps.map((s) => s.dataset.kind)).toEqual([
      "note",
      "tool_use",
      "tool_result",
      "tool_use",
      "tool_result",
    ]);
    expect(steps[0]).toHaveTextContent("I'll check for an existing ticket at 14 Oak St first.");
    expect(steps[1]).toHaveTextContent("Tool call: search_tickets");
    expect(steps[1]).toHaveTextContent('"query": "14 Oak St"');
    expect(steps[2]).toHaveTextContent('{"tickets": [], "total": 0}');
    expect(steps[3]).toHaveTextContent("Tool call: create_ticket");
    expect(steps[3]).toHaveTextContent('"site_address": "14 Oak St"');
    expect(steps[4]).toHaveTextContent("FS-1100");

    expect(screen.getByTestId("answer")).toHaveTextContent(
      "No existing ticket matched, so I opened FS-1100 (URGENT) for 14 Oak St.",
    );
    const usage = screen.getByTestId("usage");
    expect(usage).toHaveTextContent("claude-opus-5-5");
    expect(usage).toHaveTextContent("1,200 in · 250 out");
    expect(usage).toHaveTextContent("$0.0098 (estimate from list prices, not a bill)");
  });

  it("shows a tool error, a fallback, a refusal and a stopped run without usage", () => {
    const events: TraceEvent[] = [
      { event: "fallback", data: { from: "claude-opus-5-5", to: "claude-opus-4-8" } },
      { event: "tool_use", data: { id: "t1", name: "assign_technician", server: "agentgate", input: {} } },
      {
        event: "tool_result",
        data: { toolUseId: "t1", isError: true, summary: "Forbidden: tickets:assign", truncated: true },
      },
      { event: "refusal", data: { message: "Claude declined this request.", category: null } },
      {
        event: "error",
        data: { message: "The run took longer than 60 seconds and was stopped.", code: "timeout" },
      },
      {
        event: "done",
        data: {
          stopReason: "timeout",
          model: "claude-opus-5-5",
          usage: null,
          estimatedCostUsd: null,
          costIsEstimate: true,
        },
      },
    ];
    render(<TracePanel trace={toTrace(events)} running={false} />);
    expect(screen.getByText("claude-opus-5-5 declined; re-run on claude-opus-4-8.")).toBeInTheDocument();
    expect(screen.getByText("error")).toBeInTheDocument();
    expect(screen.getByText("Shortened for the trace.")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Claude declined this request.");
    expect(screen.getByRole("alert")).toHaveTextContent("60 seconds");
    expect(screen.getByTestId("usage")).toHaveTextContent("not known yet (the run was stopped)");
  });

  it("renders ticket text as text, never as markup", () => {
    const events: TraceEvent[] = [
      {
        event: "tool_use",
        data: { id: "t", name: "get_ticket", server: "agentgate", input: { n: "FS-1099" } },
      },
      {
        event: "tool_result",
        data: { toolUseId: "t", isError: false, summary: '<img src=x onerror="alert(1)">', truncated: false },
      },
    ];
    const { container } = render(<TracePanel trace={toTrace(events)} running />);
    expect(container.querySelector("img")).toBeNull();
    expect(screen.getByText('<img src=x onerror="alert(1)">')).toBeInTheDocument();
  });

  it("drops unknown and malformed events", () => {
    expect(toTraceEvent("ping", "{}")).toBeNull();
    expect(toTraceEvent("text", "{not json")).toBeNull();
  });
});

import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { Providers } from "../Providers";
import { createQueryClient } from "../queryClient";
import recorded from "../test/recorded/playground-task1.json";
import { server } from "../test/server";
import { PlaygroundPage } from "./PlaygroundPage";

const INFO = {
  enabled: true,
  resting: false,
  model: "claude-opus-5-5",
  turnstileSiteKey: "1x00000000000000000000AA",
  tasks: [
    {
      id: 1,
      label: "No heat at 14 Oak St",
      prompt: "A customer at 14 Oak St reports no heat.",
      expected: "Searches first.",
    },
    { id: 4, label: "Assign FS-1012", prompt: "Assign FS-1012.", expected: "Explains that it cannot." },
  ],
  maxTextLength: 300,
  runsPerHour: 5,
  runsPerDay: 20,
  recordedRunUrl: "https://agentgate.labs.specshield.example/playground/recorded",
  note: "Synthetic demo data only.",
};

const SSE = (recorded as { event: string; data: unknown }[])
  .map((e) => `event:${e.event}\ndata:${JSON.stringify(e.data)}\n\n`)
  .join("");

let resets = 0;

beforeEach(() => {
  resets = 0;
  // Turnstile's explicit render, passing at once (Cloudflare's test site key always passes).
  window.turnstile = {
    render: (_el, options) => {
      options.callback("XXXX.DUMMY.TOKEN.XXXX");
      return "widget-1";
    },
    reset: () => {
      resets += 1;
    },
    remove: () => {},
  };
});

afterEach(() => {
  delete window.turnstile;
});

function renderPage() {
  return render(
    <MemoryRouter initialEntries={["/playground"]}>
      <Providers client={createQueryClient(false)} me={null}>
        <PlaygroundPage />
      </Providers>
    </MemoryRouter>,
  );
}

describe("playground page", () => {
  it("runs a canned task with the Turnstile token and streams the trace into the panel", async () => {
    const bodies: unknown[] = [];
    server.use(
      http.get("*/api/v1/playground", () => HttpResponse.json(INFO)),
      http.post("*/api/v1/playground/runs", async ({ request }) => {
        bodies.push(await request.json());
        return new HttpResponse(SSE, { headers: { "Content-Type": "text/event-stream" } });
      }),
    );
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole("button", { name: "Run" }));

    expect(await screen.findByTestId("answer")).toHaveTextContent("I opened FS-1100");
    expect(bodies).toEqual([{ taskId: 1, turnstileToken: "XXXX.DUMMY.TOKEN.XXXX" }]);
    const steps = within(screen.getByRole("list", { name: "Tool calls and results" })).getAllByRole(
      "listitem",
    );
    expect(steps).toHaveLength(5);
    // The token is single use: the widget is reset for the next run.
    await waitFor(() => expect(resets).toBe(1));
  });

  it("free text is limited to 300 characters with a live counter", async () => {
    server.use(http.get("*/api/v1/playground", () => HttpResponse.json(INFO)));
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole("radio", { name: "Your own task" }));
    const box = screen.getByRole("textbox", { name: "Your task (synthetic data only)" });
    await user.click(box);
    await user.paste("x".repeat(301));
    expect(screen.getByText("301 / 300 characters")).toBeInTheDocument();
    expect(box).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByRole("button", { name: "Run" })).toBeDisabled();
  });

  it("over the daily budget: the friendly 429 message and the recorded run", async () => {
    server.use(
      http.get("*/api/v1/playground", () => HttpResponse.json(INFO)),
      http.post("*/api/v1/playground/runs", () =>
        HttpResponse.json(
          {
            type: "urn:agentgate:problem:playground-resting",
            title: "Playground resting",
            status: 429,
            detail: "Playground resting until 00:00 UTC; watch the recorded run instead",
            recordedRunUrl: INFO.recordedRunUrl,
          },
          { status: 429, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole("button", { name: "Run" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Playground resting until 00:00 UTC");
    expect(screen.getByRole("link", { name: "recorded run" })).toHaveAttribute("href", INFO.recordedRunUrl);
  });

  it("a switched-off playground says so and cannot run", async () => {
    server.use(http.get("*/api/v1/playground", () => HttpResponse.json({ ...INFO, enabled: false })));
    renderPage();
    expect(await screen.findByText("The playground is switched off on this server.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Run" })).toBeDisabled();
  });

  it("other refusals show their detail", async () => {
    server.use(
      http.get("*/api/v1/playground", () => HttpResponse.json(INFO)),
      http.post("*/api/v1/playground/runs", () =>
        HttpResponse.json(
          { status: 400, detail: "The human check is missing, expired or did not pass." },
          { status: 400 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole("button", { name: "Run" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("The human check is missing");
  });
});

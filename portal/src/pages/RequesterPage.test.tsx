import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { REQUESTER, ticket } from "../test/fixtures";
import { renderAs } from "../test/render";
import { server } from "../test/server";
import { validate } from "../lib/validation";
import { RequesterPage } from "./RequesterPage";

describe("AG-F01 requester: New request form", () => {
  it("shows a message for each invalid field, tied to its labelled input, and moves focus to the first", async () => {
    const user = userEvent.setup();
    renderAs(REQUESTER, <RequesterPage />);

    await user.click(screen.getByRole("button", { name: "Raise request" }));

    const title = screen.getByLabelText("Title *");
    const priority = screen.getByLabelText("Priority *");
    const site = screen.getByLabelText("Site address *");
    expect(screen.getByLabelText("Description")).toBeInTheDocument();
    expect(title).toHaveFocus();
    expect(title).toHaveAttribute("aria-invalid", "true");
    expect(title).toHaveAccessibleDescription("Enter a title of at least 5 characters.");
    expect(priority).toHaveAccessibleDescription("Choose a priority.");
    expect(site).toHaveAccessibleDescription("Enter the site address.");
    expect(screen.getByLabelText("Description")).not.toHaveAttribute("aria-invalid");
  });

  it("sends a valid request once, with an Idempotency-Key, and lists it", async () => {
    const created = ticket({ number: "FS-2001", title: "Porch light flickers" });
    const bodies: unknown[] = [];
    const keys: (string | null)[] = [];
    let listed = false;
    server.use(
      http.post("*/api/v1/tickets", async ({ request }) => {
        bodies.push(await request.json());
        keys.push(request.headers.get("Idempotency-Key"));
        listed = true;
        return HttpResponse.json(created, { status: 201 });
      }),
      http.get("*/api/v1/tickets", () =>
        HttpResponse.json({
          items: listed ? [created] : [],
          page: 0,
          size: 50,
          totalItems: 0,
          totalPages: 0,
        }),
      ),
    );
    const user = userEvent.setup();
    renderAs(REQUESTER, <RequesterPage />);

    await user.type(screen.getByLabelText("Title *"), "  Porch light flickers ");
    await user.selectOptions(screen.getByLabelText("Priority *"), "LOW");
    await user.type(screen.getByLabelText("Site address *"), "1 Example Way");
    await user.click(screen.getByRole("button", { name: "Raise request" }));

    await waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).toEqual({
      title: "Porch light flickers",
      description: "",
      priority: "LOW",
      siteAddress: "1 Example Way",
    });
    expect(keys[0]).toMatch(/^portal-[0-9a-f]{32}$/);
    expect(await screen.findByText("Request FS-2001 raised")).toBeInTheDocument();
    const list = screen.getByRole("region", { name: "My tickets" });
    expect(
      await within(list).findByRole("button", { name: "FS-2001: Porch light flickers" }),
    ).toBeInTheDocument();
    expect(within(list).getByTestId("status-chip")).toHaveTextContent("New");
  });

  it("shows the API's message when the server refuses", async () => {
    server.use(
      http.post("*/api/v1/tickets", () =>
        HttpResponse.json(
          {
            type: "about:blank",
            title: "Invalid input",
            status: 400,
            detail: "description must contain at most 20 links",
          },
          { status: 400, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );
    const user = userEvent.setup();
    renderAs(REQUESTER, <RequesterPage />);
    await user.type(screen.getByLabelText("Title *"), "Valid title");
    await user.selectOptions(screen.getByLabelText("Priority *"), "HIGH");
    await user.type(screen.getByLabelText("Site address *"), "2 Example Way");
    await user.click(screen.getByRole("button", { name: "Raise request" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("description must contain at most 20 links");
  });

  it("applies the API's limits: length, links", () => {
    const ok = { title: "Valid", description: "", priority: "LOW" as const, siteAddress: "x" };
    expect(validate(ok)).toEqual({});
    expect(validate({ ...ok, title: "x".repeat(121) }).title).toMatch(/120/);
    expect(validate({ ...ok, description: "https://a.example ".repeat(21) }).description).toMatch(/20 links/);
    expect(validate({ ...ok, description: "https://a.example ".repeat(20) }).description).toBeUndefined();
    expect(validate({ ...ok, siteAddress: "   " }).siteAddress).toBe("Enter the site address.");
  });
});

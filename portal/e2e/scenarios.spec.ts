import { expect, test } from "@playwright/test";
import { boardColumn, PERSONA, signIn, signOut, unique } from "./support";

test("AG-E01 requester creates → staff assigns → staff requests completion → supervisor approves → CLOSED, all audited as people", async ({
  page,
}) => {
  const title = unique("Porch light flickers");

  // Requester raises the ticket.
  await signIn(page, PERSONA.requester);
  await expect(page).toHaveURL(/\/requests$/);
  await page.getByLabel("Title *").fill(title);
  await page.getByLabel("Description").fill("Flickers at dusk. Synthetic E2E ticket.");
  await page.getByLabel("Priority *").selectOption("MEDIUM");
  await page.getByLabel("Site address *").fill("7 Example Lane, Demo City, ZZ 00000");
  await page.getByRole("button", { name: "Raise request" }).click();
  const mine = page.getByRole("region", { name: "My tickets" });
  const row = mine.getByTestId("my-ticket").filter({ hasText: title });
  await expect(row.getByTestId("status-chip")).toHaveText("New");
  const number = ((await row.locator(".font-mono").textContent()) ?? "").trim();
  expect(number).toMatch(/^FS-\d+$/);
  await signOut(page);

  // Staff assigns a technician, starts work and asks for completion, all on the board.
  await signIn(page, PERSONA.staff);
  await expect(page).toHaveURL(/\/board$/);
  await boardColumn(page, "New").getByLabel(`Move ${number} to`).selectOption("ASSIGNED");
  const assign = page.getByRole("dialog", { name: `Assign a technician to ${number}` });
  await assign.getByRole("radio", { name: /Synthetic Technician C/ }).check();
  await assign.getByRole("button", { name: "Assign" }).click();
  await expect(boardColumn(page, "Assigned").getByText(title)).toBeVisible();
  await expect(boardColumn(page, "New").getByText(title)).toHaveCount(0);

  await boardColumn(page, "Assigned").getByLabel(`Move ${number} to`).selectOption("IN_PROGRESS");
  await expect(boardColumn(page, "In progress").getByText(title)).toBeVisible();

  await boardColumn(page, "In progress").getByLabel(`Move ${number} to`).selectOption("COMPLETION_REQUESTED");
  const complete = page.getByRole("dialog", { name: `Request completion of ${number}` });
  await complete.getByLabel("Note for the supervisor").fill("Replaced the fixture. Synthetic note.");
  await complete.getByRole("button", { name: "Request completion" }).click();
  await expect(boardColumn(page, "Completion requested").getByText(title)).toBeVisible();
  await signOut(page);

  // The supervisor sees who asked and what changed, then approves.
  await signIn(page, PERSONA.supervisor);
  await expect(page).toHaveURL(/\/approvals$/);
  const card = page.getByTestId("approval").filter({ hasText: title });
  await expect(card.getByTestId("requested-by")).toHaveText("Requested by Staff: Sam Staff (Cedar)");
  await expect(card.getByTestId("approval-note")).toHaveText("Replaced the fixture. Synthetic note.");
  const diff = card.getByTestId("approval-diff");
  await expect(diff.getByRole("row")).toHaveCount(5); // header + created, assigned, started, completion requested
  await expect(diff).toContainText("Requester: Riley Requester (Cedar)");
  await expect(diff).toContainText("Staff: Sam Staff (Cedar)");
  await expect(diff).toContainText("Synthetic Technician C (Cedar)");
  await expect(diff).not.toContainText("AI agent");
  await card.getByRole("button", { name: "Approve" }).click();
  await expect(page.getByText(`${number} approved and closed`, { exact: true })).toBeVisible();
  await expect(card).toHaveCount(0);

  // The audit log, people only: the newest event is the approval, and the ticket is closed.
  await page.getByRole("link", { name: "Audit log" }).click();
  await page.getByRole("radio", { name: "People (HUMAN)" }).check();
  const newest = page.getByTestId("audit-row").first();
  await expect(newest).toContainText("Completion Approved");
  await expect(newest).toContainText("Supervisor: Pat Supervisor (Cedar)");
  await newest.getByRole("button", { name: /View ticket/ }).click();
  const drawer = page.getByRole("dialog", { name: `Ticket ${number}` });
  await expect(drawer.getByTestId("status-chip")).toHaveText("Closed");
  const history = drawer.getByTestId("history").getByRole("listitem");
  await expect(history).toHaveCount(5);
  for (const step of [
    "Ticket Created",
    "Ticket Assigned",
    "Ticket Started",
    "Completion Requested",
    "Completion Approved",
  ]) {
    await expect(history.filter({ hasText: step })).toContainText("by a person");
  }
});

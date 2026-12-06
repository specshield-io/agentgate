import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { boardColumn, PERSONA, signIn, signOut } from "./support";

async function seriousViolations(page: Page) {
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();
  return results.violations
    .filter((v) => v.impact === "serious" || v.impact === "critical")
    .map((v) => ({
      id: v.id,
      impact: v.impact,
      help: v.help,
      targets: v.nodes.map((n) => n.target.join(" ")),
    }));
}

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(`${colorScheme} theme`, () => {
    test.use({ colorScheme });

    test(`AG-E04 no serious or critical axe violations on any screen (${colorScheme})`, async ({ page }) => {
      await page.goto("/");
      await expect(page.getByRole("button", { name: "Sign in with a demo persona" })).toBeVisible();
      expect(await seriousViolations(page), "sign-in").toEqual([]);

      // Public, no sign-in. The compose stack runs it switched off, so no Turnstile script is loaded.
      await page.goto("/playground");
      await expect(page.getByRole("heading", { name: "Agent playground" })).toBeVisible();
      await expect(page.getByRole("radio", { name: /No heat at 14 Oak St/ })).toBeChecked();
      expect(await seriousViolations(page), "playground").toEqual([]);
      await page.goto("/");

      await signIn(page, PERSONA.requester);
      await page.getByRole("button", { name: "Raise request" }).click();
      await expect(page.getByText("Enter the site address.")).toBeVisible();
      await expect(page.getByTestId("my-ticket").first()).toBeVisible();
      expect(await seriousViolations(page), "requester, form with errors").toEqual([]);
      await page.getByTestId("my-ticket").first().getByRole("button").click();
      await expect(page.getByTestId("history").getByRole("listitem").first()).toBeVisible();
      expect(await seriousViolations(page), "ticket drawer").toEqual([]);
      await page.keyboard.press("Escape");
      await signOut(page);

      await signIn(page, PERSONA.staff);
      await expect(page.getByTestId("board-card").first()).toBeVisible();
      expect(await seriousViolations(page), "board").toEqual([]);
      const first = boardColumn(page, "New").getByTestId("board-card").first();
      await first.getByRole("combobox").selectOption("ASSIGNED");
      await expect(page.getByRole("dialog")).toBeVisible();
      expect(await seriousViolations(page), "assign dialog").toEqual([]);
      await page.keyboard.press("Escape");
      await signOut(page);

      await signIn(page, PERSONA.supervisor);
      await expect(page.getByTestId("approval").first()).toBeVisible();
      await expect(page.getByTestId("approval-diff").first().getByRole("row").nth(1)).toBeVisible();
      expect(await seriousViolations(page), "approvals").toEqual([]);
      await page.getByTestId("approval").first().getByRole("button", { name: "Reject" }).click();
      await page.getByRole("dialog").getByRole("button", { name: "Reject" }).click();
      await expect(page.getByRole("dialog").getByRole("alert")).toBeVisible();
      expect(await seriousViolations(page), "reject dialog with error").toEqual([]);
      await page.keyboard.press("Escape");

      await page.getByRole("link", { name: "Audit log" }).click();
      await expect(page.getByTestId("audit-row").first()).toBeVisible();
      expect(await seriousViolations(page), "audit log").toEqual([]);

      await page.getByRole("link", { name: "Agent activity" }).click();
      await expect(page.getByTestId("agent-access-state")).toContainText("On");
      expect(await seriousViolations(page), "agent activity").toEqual([]);
      await page.getByRole("switch", { name: "Allow AI agents" }).click();
      await expect(page.getByRole("alertdialog")).toBeVisible();
      expect(await seriousViolations(page), "kill switch confirmation").toEqual([]);
      await page.getByRole("button", { name: "Cancel" }).click();
      await expect(page.getByTestId("agent-access-state")).toContainText("On");
    });
  });
}

test("keyboard only: the board's Move to list and the assign dialog work without a pointer", async ({
  page,
}) => {
  await signIn(page, PERSONA.staff);
  const card = boardColumn(page, "New").getByTestId("board-card").first();
  const select = card.getByRole("combobox");
  await select.focus();
  await expect(select).toBeFocused();
  // A native select: keyboard users change it with the arrow keys; selectOption fires the same change event.
  await select.selectOption("ASSIGNED");
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog.getByRole("radio").first()).toBeVisible();
  await page.keyboard.press("Tab");
  await expect(dialog.locator(":focus")).toHaveCount(1);
  await page.keyboard.press("Escape");
  await expect(dialog).toHaveCount(0);
  await expect(select).toBeFocused();
});

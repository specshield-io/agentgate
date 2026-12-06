import { expect, test, type Page } from "@playwright/test";
import { PERSONA, signIn, signOut } from "./support";

/** At 360 px every screen fits: nothing makes the page scroll sideways. Runs after agent.spec, so the feed has rows. */
test.use({ viewport: { width: 360, height: 780 } });

async function fits(page: Page, screen: string) {
  const width = await page.evaluate(() => document.documentElement.scrollWidth);
  expect(width, `${screen} is ${width} px wide at 360`).toBeLessThanOrEqual(360);
}

test("every screen fits a 360 px wide phone", async ({ page }) => {
  await signIn(page, PERSONA.requester);
  await expect(page.getByTestId("my-ticket").first()).toBeVisible();
  await fits(page, "requester");
  await signOut(page);

  await signIn(page, PERSONA.staff);
  await expect(page.getByTestId("board-card").first()).toBeVisible();
  await fits(page, "board");
  await signOut(page);

  await signIn(page, PERSONA.supervisor);
  await expect(page.getByTestId("approval-diff").first()).toBeVisible();
  await fits(page, "approvals");
  await page.getByRole("link", { name: "Audit log" }).click();
  await expect(page.getByTestId("audit-row").first()).toBeVisible();
  await fits(page, "audit log");
  await page.getByRole("link", { name: "Agent activity" }).click();
  await expect(page.getByTestId("agent-call").first()).toBeVisible();
  await fits(page, "agent activity");
});

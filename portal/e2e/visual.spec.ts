import { expect, test, type Page } from "@playwright/test";
import { PERSONA, signIn, signOut, type Persona } from "./support";

/**
 * AG-E05 visual snapshots at 390 px (phone) and 1440 px (desktop), light theme, on the freshly seeded data (this
 * project runs first). Dates are masked: the seed is relative to the day the stack started.
 */
const WIDTHS = [
  { name: "390", width: 390, height: 844 },
  { name: "1440", width: 1440, height: 900 },
];

async function snap(page: Page, name: string) {
  await expect(page).toHaveScreenshot(`${name}.png`, { fullPage: true, mask: [page.locator("time")] });
}

async function as(page: Page, persona: Persona, path: string) {
  await signIn(page, persona);
  await page.goto(path);
}

for (const size of WIDTHS) {
  test.describe(`${size.name} px`, () => {
    test.use({ viewport: { width: size.width, height: size.height }, colorScheme: "light" });

    test(`AG-E05 sign-in and requester screens at ${size.name}`, async ({ page }) => {
      await page.goto("/");
      await expect(page.getByRole("button", { name: "Sign in with a demo persona" })).toBeVisible();
      await snap(page, `signin-${size.name}`);
      await as(page, PERSONA.requester, "/requests");
      await expect(page.getByTestId("my-ticket")).toHaveCount(13);
      await snap(page, `requester-${size.name}`);
      await signOut(page);
    });

    test(`AG-E05 staff board at ${size.name}`, async ({ page }) => {
      await as(page, PERSONA.staff, "/board");
      await expect(page.getByTestId("board-card")).toHaveCount(16);
      await snap(page, `board-${size.name}`);
    });

    test(`AG-E05 supervisor screens at ${size.name}`, async ({ page }) => {
      await as(page, PERSONA.supervisor, "/approvals");
      await expect(page.getByTestId("approval")).toHaveCount(3);
      await expect(page.getByTestId("approval-diff").nth(2).getByRole("row")).toHaveCount(5);
      await snap(page, `approvals-${size.name}`);
      await page.goto("/audit");
      await expect(page.getByTestId("audit-row")).toHaveCount(20);
      await snap(page, `audit-${size.name}`);
      await page.goto("/agent-activity");
      await expect(page.getByTestId("agent-access-state")).toContainText("On");
      await expect(page.getByText("No agent has called a tool yet.")).toBeVisible();
      await snap(page, `agent-activity-${size.name}`);
    });
  });
}

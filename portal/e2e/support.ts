import { expect, type Locator, type Page } from "@playwright/test";

/** The demo personas of the first demo company (auth-server DemoPersonas). Synthetic, shared accounts. */
export const PERSONA = {
  requester: { username: "cedar.requester", name: "Riley Requester (Cedar)" },
  staff: { username: "cedar.staff", name: "Sam Staff (Cedar)" },
  supervisor: { username: "cedar.supervisor", name: "Pat Supervisor (Cedar)" },
} as const;

export type Persona = (typeof PERSONA)[keyof typeof PERSONA];

/**
 * Signs in through the real flow: the portal sends the browser to the authorization server (code + PKCE), the
 * persona is picked on its sign-in page, and the portal exchanges the code.
 */
export async function signIn(page: Page, persona: Persona): Promise<void> {
  await page.goto("/");
  await page.getByRole("button", { name: "Sign in with a demo persona" }).click();
  await page.waitForURL(/\/login/);
  await page
    .getByRole("row", { name: new RegExp(escape(persona.username)) })
    .getByRole("button")
    .click();
  await expect(page.getByTestId("signed-in-as")).toContainText(persona.name);
}

/** Signs out of the portal and the authorization server (OpenID Connect RP-initiated logout). */
export async function signOut(page: Page): Promise<void> {
  await page.getByRole("button", { name: "Sign out" }).click();
  await page.waitForURL(/\/signed-out/);
  await expect(page.getByRole("button", { name: "Sign in with a demo persona" })).toBeVisible();
}

export function boardColumn(page: Page, label: string): Locator {
  return page.getByRole("region", { name: new RegExp(`^${escape(label)}`) });
}

/** Fails the test if any script opens a dialog (an XSS payload that ran would). */
export function failOnDialogs(page: Page): void {
  page.on("dialog", (dialog) => {
    throw new Error(`Unexpected ${dialog.type()} dialog: ${dialog.message()}`);
  });
}

export function unique(prefix: string): string {
  return `${prefix} ${Date.now().toString(36)}`;
}

export function escape(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

import { defineConfig, devices } from "@playwright/test";

/**
 * End-to-end tests against the compose stack (app on 127.0.0.1:8080, auth server on localhost:9000):
 *   docker compose up --build --wait
 *   scripts/e2e-docker.sh            (pinned Playwright Linux image, so screenshots match the committed baselines)
 * Serial: the tests share one backend. "visual" runs first, on the freshly seeded data, so screenshots are stable;
 * the scenarios then change data.
 */
export default defineConfig({
  testDir: "e2e",
  fullyParallel: false,
  forbidOnly: !!process.env.CI,
  workers: 1,
  retries: 0,
  timeout: 90_000,
  expect: {
    timeout: 10_000,
    toHaveScreenshot: { maxDiffPixelRatio: 0.01, animations: "disabled", caret: "hide" },
  },
  reporter: [["list"], ["html", { open: "never" }], ["junit", { outputFile: "results/junit.xml" }]],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? "http://127.0.0.1:8080",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [
    { name: "visual", use: { ...devices["Desktop Chrome"] }, testMatch: /visual\.spec\.ts/ },
    {
      name: "e2e",
      use: { ...devices["Desktop Chrome"] },
      testIgnore: /visual\.spec\.ts/,
      dependencies: ["visual"],
    },
  ],
});

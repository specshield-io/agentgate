import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { PEOPLE, TECHNICIANS } from "./fixtures";

/** Handlers every rendered screen needs; tests add or override the ones they are about. */
export const defaultHandlers = [
  http.get("*/api/v1/meta", () =>
    HttpResponse.json({ name: "agentgate", version: "test", gitSha: "test", dataResetsAt: "03:00 UTC" }),
  ),
  http.get("*/api/v1/people", () => HttpResponse.json(PEOPLE)),
  http.get("*/api/v1/technicians", () => HttpResponse.json(TECHNICIANS)),
  http.get("*/api/v1/tickets", () =>
    HttpResponse.json({ items: [], page: 0, size: 50, totalItems: 0, totalPages: 0 }),
  ),
];

export const server = setupServer(...defaultHandlers);

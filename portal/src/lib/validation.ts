import type { NewRequest } from "../api/queries";
import { PRIORITIES } from "./labels";

export type Field = keyof NewRequest;
export type Errors = Partial<Record<Field, string>>;

/** The same limits the API checks (Ticket in agentgate-core), so most mistakes are caught before sending. */
export const LIMITS = { titleMin: 5, titleMax: 120, descriptionMax: 4000, siteMax: 200, links: 20 };
const LINK = /(?:\b[a-z][a-z0-9+.-]{1,15}:\/\/|\bwww\.)\S+/gi;

export function validate(input: NewRequest): Errors {
  const errors: Errors = {};
  const title = input.title.trim();
  if (title.length < LIMITS.titleMin)
    errors.title = `Enter a title of at least ${LIMITS.titleMin} characters.`;
  else if (title.length > LIMITS.titleMax)
    errors.title = `Keep the title to ${LIMITS.titleMax} characters or fewer.`;
  if (input.description.length > LIMITS.descriptionMax) {
    errors.description = "Keep the description to 4,000 characters or fewer.";
  } else if ((input.description.match(LINK) ?? []).length > LIMITS.links) {
    errors.description = `A description can contain at most ${LIMITS.links} links.`;
  }
  if (!PRIORITIES.includes(input.priority)) errors.priority = "Choose a priority.";
  const site = input.siteAddress.trim();
  if (!site) errors.siteAddress = "Enter the site address.";
  else if (site.length > LIMITS.siteMax)
    errors.siteAddress = `Keep the site address to ${LIMITS.siteMax} characters or fewer.`;
  return errors;
}

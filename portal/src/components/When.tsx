import { formatDateTime } from "../lib/format";

/** A date and time in UTC, as a <time> element (machine-readable; visual tests mask these). */
export function When({ iso }: { iso: string | null | undefined }) {
  if (!iso) return null;
  return <time dateTime={iso}>{formatDateTime(iso)}</time>;
}

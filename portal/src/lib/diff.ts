/** One field that an audited step changed, e.g. status IN_PROGRESS → COMPLETION_REQUESTED. */
export interface FieldChange {
  field: string;
  before: string | null;
  after: string | null;
}

/**
 * The audit trail summarises a ticket as "status=IN_PROGRESS, technician=<uuid>" before and after each step (never
 * ticket text). Returns the fields whose value differs, in a stable order.
 */
export function diffSummaries(
  before: string | null | undefined,
  after: string | null | undefined,
): FieldChange[] {
  const a = parseSummary(before);
  const b = parseSummary(after);
  const fields = [...new Set([...a.keys(), ...b.keys()])].sort(
    (x, y) => order(x) - order(y) || x.localeCompare(y),
  );
  return fields
    .filter((f) => a.get(f) !== b.get(f))
    .map((field) => ({ field, before: a.get(field) ?? null, after: b.get(field) ?? null }));
}

export function parseSummary(summary: string | null | undefined): Map<string, string> {
  const map = new Map<string, string>();
  for (const part of (summary ?? "").split(",").map((p) => p.trim())) {
    const eq = part.indexOf("=");
    if (eq > 0) map.set(part.slice(0, eq).trim(), part.slice(eq + 1).trim());
  }
  return map;
}

function order(field: string): number {
  return field === "status" ? 0 : field === "technician" ? 1 : 2;
}

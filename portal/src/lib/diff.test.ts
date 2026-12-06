import { describe, expect, it } from "vitest";
import { diffSummaries, parseSummary } from "./diff";

describe("audit summary diff", () => {
  it("lists only the fields that changed, status first", () => {
    expect(diffSummaries("status=NEW", "status=ASSIGNED, technician=t-1")).toEqual([
      { field: "status", before: "NEW", after: "ASSIGNED" },
      { field: "technician", before: null, after: "t-1" },
    ]);
  });

  it("is empty when nothing changed and tolerates missing summaries", () => {
    expect(diffSummaries("status=NEW", "status=NEW")).toEqual([]);
    expect(diffSummaries(null, "status=NEW")).toEqual([{ field: "status", before: null, after: "NEW" }]);
    expect(parseSummary("garbage, =x")).toEqual(new Map());
  });
});

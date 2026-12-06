import { describe, expect, it } from "vitest";
import { challenge, randomString, safeReturnPath } from "./oidc";

describe("OIDC helpers", () => {
  it("computes the S256 PKCE challenge (RFC 7636, appendix B)", async () => {
    expect(await challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")).toBe(
      "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
    );
  });

  it("makes URL-safe random verifiers of 43 characters or more", () => {
    const v = randomString(48);
    expect(v).toMatch(/^[A-Za-z0-9_-]{64}$/);
    expect(randomString(48)).not.toBe(v);
  });

  it("only returns to paths of this site", () => {
    expect(safeReturnPath("/board?ticket=1")).toBe("/board?ticket=1");
    expect(safeReturnPath("https://evil.example/")).toBe("/");
    expect(safeReturnPath("//evil.example/")).toBe("/");
    expect(safeReturnPath("/\\evil.example")).toBe("/");
    expect(safeReturnPath("/callback?code=x")).toBe("/");
    expect(safeReturnPath(null)).toBe("/");
  });
});

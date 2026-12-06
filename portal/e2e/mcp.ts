import { expect, type Browser, type APIRequestContext } from "@playwright/test";
import { createHash, randomBytes } from "node:crypto";
import { escape } from "./support";

/**
 * A scripted MCP client: no LLM, a fixed sequence of tool calls. It connects like any MCP client would: Protected
 * Resource Metadata, Dynamic Client Registration, authorization code + PKCE with the user's sign-in and consent in a
 * browser, then JSON-RPC over Streamable HTTP. Its tokens are for /mcp only, and it acts as an AGENT for the user.
 */
export class ScriptedAgent {
  private nextId = 1;

  private constructor(
    private readonly request: APIRequestContext,
    private readonly mcpUrl: string,
    private readonly token: string,
    readonly clientId: string,
  ) {}

  static async connect(
    browser: Browser,
    request: APIRequestContext,
    username: string,
  ): Promise<ScriptedAgent> {
    const base = process.env.E2E_BASE_URL ?? "http://127.0.0.1:8080";
    const prm = await json(request, `${base}/.well-known/oauth-protected-resource/mcp`);
    const resource = prm.resource as string;
    const issuer = (prm.authorization_servers as string[])[0] ?? "";
    const as = await json(request, node(`${issuer}/.well-known/oauth-authorization-server`));

    const redirectUri = "http://127.0.0.1:53682/callback";
    const registered = await request.post(node(as.registration_endpoint as string), {
      data: {
        client_name: "AgentGate E2E scripted agent",
        redirect_uris: [redirectUri],
        grant_types: ["authorization_code", "refresh_token"],
        response_types: ["code"],
        token_endpoint_auth_method: "none",
        scope: "tickets:read tickets:write tickets:assign",
      },
    });
    expect(registered.status(), await registered.text()).toBe(201);
    const clientId = (await registered.json()).client_id as string;

    const verifier = randomBytes(32).toString("base64url");
    const challenge = createHash("sha256").update(verifier).digest("base64url");
    const authorize = new URL(as.authorization_endpoint as string);
    authorize.search = new URLSearchParams({
      response_type: "code",
      client_id: clientId,
      redirect_uri: redirectUri,
      scope: "tickets:read tickets:write tickets:assign",
      state: "e2e-state",
      code_challenge: challenge,
      code_challenge_method: "S256",
      resource,
    }).toString();

    // The user signs in and consents in a browser of their own. The authorization server then redirects to the
    // client's loopback address, where nothing listens: the code is read from that request (redirect hops cannot
    // be routed, but they are reported).
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto(authorize.toString());
    await page
      .getByRole("row", { name: new RegExp(escape(username)) })
      .getByRole("button")
      .click();
    const callback = page.waitForRequest((r) => r.url().startsWith(redirectUri));
    await page.getByRole("button", { name: "Allow" }).click();
    const code = new URL((await callback).url()).searchParams.get("code") ?? "";
    expect(code).not.toBe("");
    await context.close();

    const token = await request.post(node(as.token_endpoint as string), {
      form: {
        grant_type: "authorization_code",
        code,
        redirect_uri: redirectUri,
        client_id: clientId,
        code_verifier: verifier,
        resource,
      },
    });
    expect(token.status(), await token.text()).toBe(200);
    return new ScriptedAgent(request, resource, (await token.json()).access_token as string, clientId);
  }

  /** tools/call; returns the result (structuredContent, content, isError). */
  async call(tool: string, args: Record<string, unknown>): Promise<ToolResult> {
    const response = await this.request.post(this.mcpUrl, {
      headers: {
        Authorization: `Bearer ${this.token}`,
        Accept: "application/json, text/event-stream",
        "Content-Type": "application/json",
        "MCP-Protocol-Version": "2025-11-25",
      },
      data: {
        jsonrpc: "2.0",
        id: this.nextId++,
        method: "tools/call",
        params: { name: tool, arguments: args },
      },
    });
    expect(response.status(), await response.text()).toBe(200);
    const body = await response.text();
    const message = JSON.parse(body.startsWith("{") ? body : sseData(body)) as {
      result?: ToolResult;
      error?: unknown;
    };
    if (!message.result) throw new Error(`MCP error: ${JSON.stringify(message.error)}`);
    return message.result;
  }
}

export interface ToolResult {
  isError?: boolean;
  content: { type: string; text: string }[];
  structuredContent?: Record<string, unknown>;
}

/** Text of the first content block. */
export function text(result: ToolResult): string {
  return result.content[0]?.text ?? "";
}

function sseData(body: string): string {
  return body
    .split("\n")
    .filter((line) => line.startsWith("data:"))
    .map((line) => line.slice(5).trim())
    .join("");
}

/** Node resolves "localhost" to ::1 first, where nothing listens; the browser falls back by itself. */
function node(url: string): string {
  return url.replace("//localhost:", "//127.0.0.1:");
}

async function json(request: APIRequestContext, url: string): Promise<Record<string, unknown>> {
  const response = await request.get(url);
  expect(response.status(), url).toBe(200);
  return (await response.json()) as Record<string, unknown>;
}

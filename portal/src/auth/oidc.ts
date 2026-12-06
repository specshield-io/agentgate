/**
 * OpenID Connect sign-in against the AgentGate authorization server: authorization code + PKCE (S256), with the RFC
 * 8707 resource indicator of the REST API. The portal is a public client ("agentgate-portal"); it never sees a
 * password (the persona picker is the authorization server's sign-in page).
 *
 * Tokens are kept in memory only. A reload signs in again by redirect: the authorization server still has the
 * session and the portal needs no consent, so it comes straight back. Only the PKCE verifier and state live in
 * sessionStorage, for the length of one redirect.
 */

export const CLIENT_ID = "agentgate-portal";
export const SCOPES = "openid tickets:read tickets:write tickets:assign";

const FLOW_KEY = "agentgate.signin";
const SIGNED_IN_KEY = "agentgate.signedIn";

interface Endpoints {
  resource: string;
  issuer: string;
  authorization_endpoint: string;
  token_endpoint: string;
  end_session_endpoint?: string;
}

export interface Tokens {
  accessToken: string;
  refreshToken: string | null;
  idToken: string | null;
  /** Epoch milliseconds. */
  expiresAt: number;
}

interface PendingFlow {
  state: string;
  verifier: string;
  returnTo: string;
}

let endpoints: Promise<Endpoints> | null = null;
let tokens: Tokens | null = null;
let refreshing: Promise<Tokens | null> | null = null;

/** Finds the authorization server from the API's Protected Resource Metadata (RFC 9728), then its OIDC metadata. */
export function discover(): Promise<Endpoints> {
  endpoints ??= (async () => {
    const prm = await getJson<{ resource: string; authorization_servers: string[] }>(
      `${window.location.origin}/.well-known/oauth-protected-resource/api`,
    );
    const issuer = prm.authorization_servers[0];
    if (!issuer) throw new Error("The API names no authorization server.");
    const metadata = await getJson<Omit<Endpoints, "resource">>(`${issuer}/.well-known/openid-configuration`);
    return { ...metadata, resource: prm.resource };
  })().catch((error: unknown) => {
    endpoints = null;
    throw error;
  });
  return endpoints;
}

/** Starts the redirect to the authorization server. Resolves never (the page navigates away). */
export async function signIn(returnTo: string): Promise<void> {
  const ep = await discover();
  const verifier = randomString(48);
  const state = randomString(24);
  const flow: PendingFlow = { state, verifier, returnTo };
  sessionStorage.setItem(FLOW_KEY, JSON.stringify(flow));
  const url = new URL(ep.authorization_endpoint);
  url.search = new URLSearchParams({
    response_type: "code",
    client_id: CLIENT_ID,
    redirect_uri: redirectUri(),
    scope: SCOPES,
    state,
    code_challenge: await challenge(verifier),
    code_challenge_method: "S256",
    resource: ep.resource,
  }).toString();
  window.location.assign(url.toString());
}

/** Handles /callback: checks the state, exchanges the code. Returns where to go next. */
export async function completeSignIn(callbackUrl: string): Promise<string> {
  const params = new URL(callbackUrl).searchParams;
  const raw = sessionStorage.getItem(FLOW_KEY);
  sessionStorage.removeItem(FLOW_KEY);
  const error = params.get("error");
  if (error) throw new Error(`Sign-in was not completed (${error}).`);
  const flow = raw ? (JSON.parse(raw) as PendingFlow) : null;
  const code = params.get("code");
  if (!flow || !code || params.get("state") !== flow.state) {
    throw new Error("This sign-in response does not match a sign-in this browser started.");
  }
  const ep = await discover();
  await tokenRequest(ep, {
    grant_type: "authorization_code",
    code,
    redirect_uri: redirectUri(),
    client_id: CLIENT_ID,
    code_verifier: flow.verifier,
    resource: ep.resource,
  });
  sessionStorage.setItem(SIGNED_IN_KEY, "1");
  return safeReturnPath(flow.returnTo);
}

/** A current access token, refreshed first when it expires within 30 seconds; null when signed out. */
export async function accessToken(): Promise<string | null> {
  if (!tokens) return null;
  if (tokens.expiresAt - Date.now() > 30_000) return tokens.accessToken;
  const refreshed = await refresh();
  return refreshed?.accessToken ?? null;
}

/** Uses the refresh token (rotating); on failure the user is signed out of the portal. */
export function refresh(): Promise<Tokens | null> {
  const current = tokens;
  if (!current?.refreshToken) return Promise.resolve(null);
  refreshing ??= discover()
    .then((ep) =>
      tokenRequest(ep, {
        grant_type: "refresh_token",
        refresh_token: current.refreshToken ?? "",
        client_id: CLIENT_ID,
      }),
    )
    .catch(() => {
      tokens = null;
      return null;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

/** Forgets the tokens and ends the authorization server's session (RP-initiated logout), so another persona can sign in. */
export async function signOut(): Promise<void> {
  const idToken = tokens?.idToken;
  tokens = null;
  sessionStorage.removeItem(SIGNED_IN_KEY);
  const ep = await discover().catch(() => null);
  if (ep?.end_session_endpoint && idToken) {
    const url = new URL(ep.end_session_endpoint);
    url.search = new URLSearchParams({
      id_token_hint: idToken,
      client_id: CLIENT_ID,
      post_logout_redirect_uri: `${window.location.origin}/signed-out`,
    }).toString();
    window.location.assign(url.toString());
    return;
  }
  window.location.assign("/signed-out");
}

/** Whether this tab signed in before (a reload should sign in again without asking). */
export function wasSignedIn(): boolean {
  return sessionStorage.getItem(SIGNED_IN_KEY) === "1";
}

export function hasTokens(): boolean {
  return tokens !== null;
}

/** For tests: pretend to be signed in with this access token. */
export function setTokensForTest(accessTokenValue: string | null): void {
  tokens = accessTokenValue
    ? { accessToken: accessTokenValue, refreshToken: null, idToken: null, expiresAt: Date.now() + 600_000 }
    : null;
}

/** Only same-origin paths: a crafted returnTo must not send the user elsewhere. */
export function safeReturnPath(returnTo: string | null | undefined): string {
  if (!returnTo || !returnTo.startsWith("/") || returnTo.startsWith("//") || returnTo.startsWith("/\\")) {
    return "/";
  }
  return returnTo.startsWith("/callback") ? "/" : returnTo;
}

function redirectUri(): string {
  return `${window.location.origin}/callback`;
}

async function tokenRequest(ep: Endpoints, form: Record<string, string>): Promise<Tokens> {
  const response = await fetch(ep.token_endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
    body: new URLSearchParams(form),
  });
  if (!response.ok) throw new Error(`Token request failed (${response.status}).`);
  const body = (await response.json()) as {
    access_token: string;
    refresh_token?: string;
    id_token?: string;
    expires_in?: number;
  };
  tokens = {
    accessToken: body.access_token,
    refreshToken: body.refresh_token ?? tokens?.refreshToken ?? null,
    idToken: body.id_token ?? tokens?.idToken ?? null,
    expiresAt: Date.now() + (body.expires_in ?? 300) * 1000,
  };
  return tokens;
}

async function getJson<T>(url: string): Promise<T> {
  const response = await fetch(url, { headers: { Accept: "application/json" } });
  if (!response.ok) throw new Error(`${url} answered ${response.status}`);
  return (await response.json()) as T;
}

export function randomString(bytes: number): string {
  return base64Url(crypto.getRandomValues(new Uint8Array(bytes)));
}

export async function challenge(verifier: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier));
  return base64Url(new Uint8Array(digest));
}

function base64Url(bytes: Uint8Array): string {
  let binary = "";
  bytes.forEach((b) => (binary += String.fromCharCode(b)));
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

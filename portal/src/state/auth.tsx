import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import { useLocation, useNavigate } from "react-router";
import { describe, type Me } from "../api/client";
import { fetchMe } from "../api/queries";
import * as oidc from "../auth/oidc";

type Status = "loading" | "signed-out" | "signed-in" | "error";

interface AuthState {
  status: Status;
  me: Me | null;
  error: string | null;
  signIn: () => void;
  signOut: () => void;
}

const AuthContext = createContext<AuthState | null>(null);

/** The /callback exchange must run once, even under StrictMode's double effects. */
let callback: Promise<string> | null = null;

/**
 * Signs the user in with OpenID Connect (auth/oidc.ts) and loads who they are (GET /api/v1/me). Tests pass `initial`
 * to start signed in without a redirect.
 */
export function AuthProvider({ children, initial }: { children: ReactNode; initial?: Me | null }) {
  const [status, setStatus] = useState<Status>(
    initial ? "signed-in" : initial === null ? "signed-out" : "loading",
  );
  const [me, setMe] = useState<Me | null>(initial ?? null);
  const [error, setError] = useState<string | null>(null);
  const navigate = useNavigate();
  const location = useLocation();

  useEffect(() => {
    if (initial !== undefined) return;
    let cancelled = false;
    const load = async () => {
      try {
        if (location.pathname === "/callback") {
          callback ??= oidc.completeSignIn(window.location.href);
          const next = await callback;
          if (cancelled) return;
          navigate(next, { replace: true });
        } else if (!oidc.hasTokens()) {
          if (oidc.wasSignedIn() && location.pathname !== "/signed-out") {
            await oidc.signIn(location.pathname + location.search);
            return;
          }
          setStatus("signed-out");
          return;
        }
        const who = await fetchMe();
        if (cancelled) return;
        setMe(who);
        setStatus("signed-in");
      } catch (e) {
        if (cancelled) return;
        setError(describe(e));
        setStatus("error");
      }
    };
    void load();
    return () => {
      cancelled = true;
    };
    // Runs once per page load: later navigation inside the app does not sign in again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const signIn = useCallback(() => {
    setStatus("loading");
    const here = location.pathname === "/signed-out" ? "/" : location.pathname + location.search;
    oidc.signIn(here).catch((e: unknown) => {
      setError(describe(e));
      setStatus("error");
    });
  }, [location.pathname, location.search]);

  const signOut = useCallback(() => {
    setMe(null);
    setStatus("loading");
    void oidc.signOut();
  }, []);

  const value = useMemo(() => ({ status, me, error, signIn, signOut }), [status, me, error, signIn, signOut]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error("useAuth outside AuthProvider");
  return auth;
}

/** The signed-in user; only for screens rendered after sign-in. */
export function useMe(): Me {
  const { me } = useAuth();
  if (!me) throw new Error("useMe before sign-in");
  return me;
}

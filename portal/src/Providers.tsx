import { QueryClientProvider, type QueryClient } from "@tanstack/react-query";
import type { ReactNode } from "react";
import type { Me } from "./api/client";
import { AuthProvider } from "./state/auth";
import { ToastProvider } from "./state/toast";

export function Providers({
  children,
  client,
  me,
}: {
  children: ReactNode;
  client: QueryClient;
  /** Tests: start signed in as this user (or signed out with null) instead of running the OIDC flow. */
  me?: Me | null;
}) {
  return (
    <QueryClientProvider client={client}>
      <AuthProvider initial={me}>
        <ToastProvider>{children}</ToastProvider>
      </AuthProvider>
    </QueryClientProvider>
  );
}

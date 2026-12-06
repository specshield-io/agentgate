import { QueryClient } from "@tanstack/react-query";

/** One retry for reads; tests pass false. Mutations never retry (they are not all idempotent). */
export function createQueryClient(retry: boolean | number = 1): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: { retry, refetchOnWindowFocus: true },
      mutations: { retry: false },
    },
  });
}

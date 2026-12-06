import { render } from "@testing-library/react";
import type { ReactElement } from "react";
import { MemoryRouter } from "react-router";
import type { Me } from "../api/client";
import { setTokensForTest } from "../auth/oidc";
import { Providers } from "../Providers";
import { createQueryClient } from "../queryClient";

/** Renders inside every provider, signed in as `me` (with a fake token the MSW handlers ignore). */
export function renderAs(me: Me, ui: ReactElement, path = "/") {
  setTokensForTest("test-token");
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Providers client={createQueryClient(false)} me={me}>
        {ui}
      </Providers>
    </MemoryRouter>,
  );
}

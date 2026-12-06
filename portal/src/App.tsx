import { LogIn, LogOut, ShieldCheck } from "lucide-react";
import type { ReactNode } from "react";
import { Link, Navigate, NavLink, Route, Routes } from "react-router";
import type { Role } from "./api/client";
import { Banner } from "./components/Banner";
import { TicketDrawer } from "./components/TicketDrawer";
import { ROLE_LABEL } from "./lib/labels";
import { AgentActivityPage } from "./pages/AgentActivityPage";
import { ApprovalsPage } from "./pages/ApprovalsPage";
import { AuditPage } from "./pages/AuditPage";
import { BoardPage } from "./pages/BoardPage";
import { PlaygroundPage } from "./pages/PlaygroundPage";
import { RequesterPage } from "./pages/RequesterPage";
import { useAuth } from "./state/auth";

interface Section {
  to: string;
  label: string;
  roles: Role[];
}

/** The screens, in navigation order, and who sees them. Routes must also be listed in PortalRoutes.java. */
const SECTIONS: Section[] = [
  { to: "/requests", label: "My requests", roles: ["REQUESTER"] },
  { to: "/approvals", label: "Approvals", roles: ["SUPERVISOR"] },
  { to: "/board", label: "Board", roles: ["STAFF", "SUPERVISOR"] },
  { to: "/audit", label: "Audit log", roles: ["SUPERVISOR"] },
  { to: "/agent-activity", label: "Agent activity", roles: ["SUPERVISOR"] },
];

const HOME: Record<Role, string> = { REQUESTER: "/requests", STAFF: "/board", SUPERVISOR: "/approvals" };

const tab = ({ isActive }: { isActive: boolean }) =>
  `rounded-md px-3 py-1.5 text-sm font-medium whitespace-nowrap focus-ring ${
    isActive
      ? "bg-zinc-900 text-white dark:bg-zinc-100 dark:text-zinc-900"
      : "text-zinc-700 hover:bg-zinc-100 dark:text-zinc-300 dark:hover:bg-zinc-800"
  }`;

/** Public: no sign-in, its own human check and limits (B7). */
const PLAYGROUND = "/playground";

export function App() {
  const { status, me, error, signIn, signOut } = useAuth();

  let content: ReactNode;
  if (status === "loading") {
    content = <p role="status">Signing you in…</p>;
  } else if (status === "error") {
    content = (
      <div className="card max-w-xl space-y-3">
        <h2 className="text-lg font-semibold">Sign-in did not work</h2>
        <p>{error}</p>
        <button type="button" className="btn btn-primary" onClick={signIn}>
          Try again
        </button>
      </div>
    );
  } else if (status === "signed-out" || !me) {
    content = <SignInScreen onSignIn={signIn} />;
  } else {
    const allowed = (roles: Role[]) => roles.includes(me.role);
    const guard = (roles: Role[], page: ReactNode) => (allowed(roles) ? page : <NotForYou />);
    content = (
      <>
        <Routes>
          <Route path="/requests" element={guard(["REQUESTER"], <RequesterPage />)} />
          <Route path="/board" element={guard(["STAFF", "SUPERVISOR"], <BoardPage />)} />
          <Route path="/approvals" element={guard(["SUPERVISOR"], <ApprovalsPage />)} />
          <Route path="/audit" element={guard(["SUPERVISOR"], <AuditPage />)} />
          <Route path="/agent-activity" element={guard(["SUPERVISOR"], <AgentActivityPage />)} />
          <Route path="*" element={<Navigate to={HOME[me.role]} replace />} />
        </Routes>
        <TicketDrawer />
      </>
    );
  }

  return (
    <>
      <a href="#main" className="skip-link">
        Skip to content
      </a>
      <Banner />
      <header className="border-b border-zinc-200 dark:border-zinc-800">
        <div className="mx-auto flex max-w-screen-2xl flex-wrap items-center justify-between gap-3 px-4 py-3">
          <p className="flex items-center gap-2 text-lg font-semibold">
            <ShieldCheck aria-hidden="true" className="size-5 text-teal-700 dark:text-teal-400" />
            AgentGate
          </p>
          <nav aria-label="Sections" className="-mx-1 flex max-w-full gap-1 overflow-x-auto px-1">
            {me &&
              status === "signed-in" &&
              SECTIONS.filter((s) => s.roles.includes(me.role)).map((s) => (
                <NavLink key={s.to} to={s.to} className={tab}>
                  {s.label}
                </NavLink>
              ))}
            <NavLink to={PLAYGROUND} className={tab}>
              Playground
            </NavLink>
          </nav>
          {me && status === "signed-in" ? (
            <div className="flex flex-wrap items-center gap-2 text-sm">
              <span data-testid="signed-in-as">
                {me.displayName}{" "}
                <span className="muted">
                  ({ROLE_LABEL[me.role]}, {me.tenantName})
                </span>
              </span>
              <button type="button" className="btn" onClick={signOut}>
                <LogOut aria-hidden="true" className="size-4" />
                Sign out
              </button>
            </div>
          ) : (
            status === "signed-out" && (
              <button type="button" className="btn" onClick={signIn}>
                <LogIn aria-hidden="true" className="size-4" />
                Sign in
              </button>
            )
          )}
        </div>
      </header>
      <main id="main" className="mx-auto max-w-screen-2xl px-4 py-6">
        <Routes>
          {/* Public: shown signed in or not, while sign-in is still loading too. */}
          <Route path="/playground" element={<PlaygroundPage />} />
          <Route path="*" element={content} />
        </Routes>
      </main>
    </>
  );
}

function SignInScreen({ onSignIn }: { onSignIn: () => void }) {
  return (
    <div className="max-w-2xl space-y-4">
      <h1 className="text-2xl font-semibold">AgentGate portal</h1>
      <p>
        Service tickets for a fictional field-service company. Requesters raise tickets, staff work them, and
        supervisors approve completed work. AI agents can help through the MCP server, but only a person
        signed in here as a supervisor can approve.
      </p>
      <p>
        Sign in on the AgentGate sign-in page and choose one of the six demo personas there (requester, staff
        or supervisor of two made-up companies). Their password is public: never use a real one.
      </p>
      <button type="button" className="btn btn-primary" onClick={onSignIn}>
        <LogIn aria-hidden="true" className="size-4" />
        Sign in with a demo persona
      </button>
      <p>
        Or, without signing in, watch Claude work through the guardrails in the{" "}
        <Link className="link" to={PLAYGROUND}>
          agent playground
        </Link>
        .
      </p>
    </div>
  );
}

function NotForYou() {
  return (
    <div className="card max-w-xl">
      <h1 className="text-lg font-semibold">Not available for your role</h1>
      <p className="mt-2">This screen is for another role. Use the sections above.</p>
    </div>
  );
}

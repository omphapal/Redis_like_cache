import { flushSync } from "react-dom";
import { useEffect, useRef, useState, lazy, Suspense } from "react";
import { createRoot } from "react-dom/client";
import {
  Database,
  PanelsTopLeft,
  ChartSpline,
  Activity,
  SquareTerminal,
  Moon,
  Sun,
  PanelLeft,
  Command,
  ShieldCheck,
  ArrowRight,
  KeyRound,
  Search,
  X,
  Monitor,
  Keyboard,
} from "lucide-react";
import { api, useStream, Session, clock } from "./api";
import Explorer from "./Explorer";
import Console from "./Console";
import "./style.css";
const Insights = lazy(() => import("./Insights"));
const Overview = lazy(() => import("./Overview"));
function Brand() {
  return (
    <div className="brand">
      <svg
        width="30"
        height="32"
        viewBox="0 0 30 32"
        fill="currentColor"
        aria-hidden="true"
      >
        <path d="M15 0 29 7 15 14 1 7ZM1 11 13 17V23L1 17ZM17 17 29 11V17L17 23ZM1 21 15 28 29 21V26L15 32 1 26Z" />
      </svg>
      <strong>OmCache</strong>
    </div>
  );
}
function App() {
  const [session, set] = useState<Session | null>(),
    [error, fail] = useState(""),
    [busy, lock] = useState(false);
  async function authenticate(code?: string) {
    lock(true);
    fail("");
    try {
      if (code) await api("session", { code });
      set(await api<Session>("status"));
    } catch (e) {
      if (code) fail((e as Error).message);
      set(null);
    } finally {
      lock(false);
    }
  }
  useEffect(() => {
    function reset() {
      set(null);
    }
    window.addEventListener("locked", reset);
    authenticate();
    return () => window.removeEventListener("locked", reset);
  }, []);
  if (session === undefined) return <main className="center">Connecting…</main>;
  if (!session)
    return (
      <main className="center login">
        <form
          onSubmit={(e) => {
            e.preventDefault();
            const f = e.currentTarget;
            authenticate(String(new FormData(f).get("code")).trim());
            f.reset();
          }}
        >
          <Brand />
          <h1>Connect to Studio</h1>
          <p>
            Enter the one-time code printed in your OmCache server terminal.
          </p>
          <label htmlFor="code">Startup code</label>
          <div className="field">
            <KeyRound />
            <input
              required
              autoFocus
              id="code"
              name="code"
              type="password"
              autoComplete="off"
              placeholder="Paste startup code"
            />
          </div>
          {error && <p role="alert">{error}</p>}
          <button className="primary" disabled={busy}>
            Connect <ArrowRight />
          </button>
          <small>
            <ShieldCheck /> Local session · Read-only access
          </small>
        </form>
      </main>
    );
  return <Workspace session={session} />;
}
function Workspace({ session: s }: { session: Session }) {
  const { live, samples } = useStream(s.instanceId),
    last = samples.at(-1);
  const [dark, theme] = useState(() => localStorage.theme === "dark"),
    [collapsed, fold] = useState(false),
    [overview, page] = useState<boolean | "insights">(false),
    [dock, open] = useState(false);
  const palette = useRef<HTMLDialogElement>(null),
    previous = useRef<HTMLElement | null>(null);
  function showConsole() {
    if (!dock) previous.current = document.activeElement as HTMLElement;
    open(true);
    requestAnimationFrame(() => document.getElementById("command")?.focus());
  }
  function close() {
    open(false);
    previous.current?.focus();
  }
  function search() {
    flushSync(() => {
      page(false);
      window.dispatchEvent(new Event("findKey"));
    });
    requestAnimationFrame(() => document.getElementById("query")?.focus());
  }
  useEffect(() => {
    localStorage.theme = dark ? "dark" : "light";
    document.documentElement.dataset.theme = localStorage.theme;
  }, [dark]);
  useEffect(() => {
    function keys(e: KeyboardEvent) {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        palette.current?.showModal();
      } else if (palette.current?.open) return;
      else if (e.key === "/" && !(e.target instanceof HTMLInputElement)) {
        e.preventDefault();
        search();
      } else if (e.key === "Escape" && dock) {
        e.stopPropagation();
        close();
      }
    }
    document.addEventListener("keydown", keys, true);
    return () => document.removeEventListener("keydown", keys, true);
  }, [dock]);
  const mode = dark ? "Light mode" : "Dark mode",
    Theme = dark ? Sun : Moon;
  return (
    <div className={"shell " + (collapsed ? "compact" : "")}>
      <nav aria-label="Workspace">
        <Brand />
        <small>Explore</small>
        <button
          title="Explorer"
          aria-label="Explorer"
          aria-current={!overview ? "page" : undefined}
          onClick={() => page(false)}
        >
          <PanelsTopLeft />
          <span>Explorer</span>
        </button>
        <small>Observe</small>
        <button
          title="Overview"
          aria-label="Overview"
          aria-current={overview === true ? "page" : undefined}
          onClick={() => page(true)}
        >
          <ChartSpline />
          <span>Overview</span>
        </button>
        <button
          title="Insights"
          aria-label="Insights"
          aria-current={overview === "insights" ? "page" : undefined}
          onClick={() => page("insights")}
        >
          <Activity />
          <span>Insights</span>
        </button>
        <small>Manage</small>
        <button
          title="Console"
          aria-label="Console"
          aria-pressed={dock}
          onClick={dock ? close : showConsole}
        >
          <SquareTerminal />
          <span>Console</span>
        </button>
        <div className="grow" />
        <button
          className="desktop"
          onClick={() => palette.current?.showModal()}
          title="Shortcuts"
        >
          <Keyboard />
          <span>Shortcuts</span>
        </button>
        <button title={mode} aria-label={mode} onClick={() => theme(!dark)}>
          <Theme />
          <span>{mode}</span>
        </button>
      </nav>
      <div className="body">
        <header>
          <button
            className="desktop"
            aria-label="Toggle navigation"
            onClick={() => fold(!collapsed)}
          >
            <PanelLeft />
          </button>
          <Monitor />
          <strong title={s.instanceId}>
            Local{s.serverPort ? " :" + s.serverPort : ""}
          </strong>
          <span>/</span>
          <Database /> DB {s.db}
          <span className="permission">
            <ShieldCheck />
            {s.permission}
          </span>
          <div className="grow" />
          <span className={"status " + (live ? "ok" : "")}>
            <i />
            {live ? "Live" : "Reconnecting"}
          </span>
          <time>{last && clock(last.at)}</time>
          <button
            className="shortcut"
            aria-label="Command palette"
            onClick={() => palette.current?.showModal()}
          >
            <Command /> <span>Ctrl K</span>
          </button>
        </header>
        <main>
          <div hidden={!!overview} className="explorerWrap">
            <Explorer
              active={!overview}
              live={live}
              diagnostics={s.diagnostics}
              sample={last}
            />
          </div>
          {overview && (
            <Suspense fallback="Loading charts…">
              {overview === "insights" ? (
                <Insights last={last} />
              ) : (
                <Overview samples={samples} dark={dark} />
              )}
            </Suspense>
          )}
        </main>
        <Console active={dock} close={close} />
      </div>
      <dialog ref={palette} aria-label="Command palette">
        <div className="bar">
          <h2>Quick actions</h2>
          <button aria-label="Close" onClick={() => palette.current?.close()}>
            <X />
          </button>
        </div>
        <button
          onClick={() => {
            palette.current?.close();
            search();
          }}
        >
          <Search />
          Search keys <kbd>/</kbd>
        </button>
        <button
          onClick={() => {
            palette.current?.close();
            page(true);
          }}
        >
          <ChartSpline />
          Overview
        </button>
        <button
          onClick={() => {
            palette.current?.close();
            showConsole();
          }}
        >
          <SquareTerminal />
          Open console
        </button>
        <button
          onClick={() => {
            palette.current?.close();
            theme(!dark);
          }}
        >
          <Theme />
          {mode}
        </button>
        <button
          onClick={() => {
            palette.current?.close();
            page("insights");
          }}
        >
          <Activity />
          Insights
        </button>
        <small>Ctrl / Cmd + K opens actions · Esc closes</small>
      </dialog>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(<App />);

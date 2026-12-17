import { useState, useEffect, useRef, useMemo } from "react";
import {
  Search,
  RefreshCw,
  KeyRound,
  Copy,
  X,
  Timer,
  Database,
  ArrowLeft,
  ScanSearch,
  ChevronRight,
  History,
  FileCode2,
} from "lucide-react";
import { api, Sample, decode, clock, raw, number, bytes } from "./api";
type Row = { key: string; type: string; bytes: number; pttl: number };
type Detail = Row & {
  at: number;
  value: string | null;
  truncated: boolean;
  version: string;
  count?: number;
  members?: [string, string][];
  cause?: { at: number; reason: string; source: string };
};
const HEX = Array.from({ length: 256 }, (_, b) =>
  b.toString(16).padStart(2, "0"),
);
const label = (k: string) => decode(k) ?? "Base64 " + k;
function ttl(ms: number) {
  return ms === -1
    ? "Persistent"
    : ms === -2
      ? "Missing"
      : ms < 1000
        ? ms + " ms"
        : ms < 60000
          ? (ms / 1000).toFixed(1) + " s"
          : ms < 3600000
            ? Math.floor(ms / 60000) + "m " + Math.floor((ms / 1000) % 60) + "s"
            : (ms / 3600000).toFixed(1) + " h";
}
function Badge({ type }: { type: string }) {
  return <span className={"badge " + type}>{type}</span>;
}
function CopyButton({ text }: { text: string }) {
  const [status, set] = useState("");
  return (
    <button
      aria-label="Copy key"
      title="Copy key"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(text);
          set("Copied");
        } catch {
          set("Copy failed");
        }
        setTimeout(() => set(""), 1800);
      }}
    >
      <Copy />
      {status}
    </button>
  );
}
function Inspector({
  id,
  close,
  diagnostics,
  at,
}: {
  id: string;
  close: () => void;
  diagnostics: boolean;
  at?: number;
}) {
  const [item, set] = useState<Detail>(),
    [limit, more] = useState(4096),
    [view, mode] = useState("Text"),
    [error, fail] = useState("");
  useEffect(() => {
    if (!at) return;
    const c = new AbortController();
    api<Detail>("inspect", { key: id, limit }, c.signal)
      .then((d) => {
        if (!c.signal.aborted) {
          fail("");
          set((old) =>
            old?.version === d.version && old?.value === d.value
              ? { ...d, value: old.value }
              : d,
          );
        }
      })
      .catch((e) => {
        if (!c.signal.aborted) fail(e.message);
      });
    return () => c.abort();
  }, [id, limit, at]);
  const value = item?.value;
  const views = useMemo(() => {
    if (value == null) return {};
    const text = decode(value);
    const out: Record<string, string> = {};
    if (text !== null && !/[\u0000-\u0008]/.test(text)) {
      out.Text = text;
      try {
        out.JSON = JSON.stringify(JSON.parse(text), null, 2);
      } catch {
        /* plain text */
      }
    }
    out.Hex =
      !out.Text || view === "Hex"
        ? [...raw(value)].map((b) => HEX[b]).join(" ")
        : "";
    return out;
  }, [value, view]);
  const chosen = view in views ? view : "Text" in views ? "Text" : "Hex";
  useEffect(() => {
    if (matchMedia("(max-width:900px)").matches)
      document.getElementById("closeKey")?.focus();
  }, []);
  return (
    <aside aria-label="Key inspector">
      <div className="bar">
        <h2>
          <ScanSearch /> Inspector
        </h2>
        <button id="closeKey" aria-label="Close inspector" onClick={close}>
          <ArrowLeft className="mobile" />
          <X className="desktop" />
        </button>
      </div>
      <div className="inspect">
        <div className="bar">
          <code>{label(id) || "(empty key)"}</code>
          <CopyButton text={decode(id) ?? id} />
        </div>
        {error ? (
          <p role="alert">{error}</p>
        ) : !item ? (
          <p>Inspecting…</p>
        ) : item.type === "none" ? (
          <section className="reason">
            <History />
            <h3>Why is this key missing?</h3>
            {item.cause ? (
              <>
                <strong>{item.cause.reason}</strong>
                <p>
                  {new Date(item.cause.at).toLocaleString()} ·{" "}
                  {item.cause.source}
                </p>
              </>
            ) : (
              <>
                <strong>No recorded cause</strong>
                <p>Check the instance, database and filter.</p>
              </>
            )}
            <small>
              {diagnostics
                ? "Last 256 diagnostic events retained"
                : "Diagnostics disabled"}
            </small>
          </section>
        ) : (
          <>
            <dl>
              <dt>Type</dt>
              <dd>
                <Badge type={item.type} />
              </dd>
              <dt>Value size</dt>
              <dd>{number(item.bytes)} bytes</dd>
              <dt>Time to live</dt>
              <dd>
                <Timer />
                {ttl(item.pttl)}
              </dd>
              <dt>Refreshed</dt>
              <dd>{clock(item.at)}</dd>
            </dl>
            <div className="bar">
              <h3>Value</h3>
              <div className="tabs">
                {Object.keys(views).map((v) => (
                  <button
                    key={v}
                    aria-pressed={chosen === v}
                    onClick={() => mode(v)}
                  >
                    {v}
                  </button>
                ))}
              </div>
            </div>
            {item.members ? (
              <>
                <small>
                  {item.members.length} of {item.count} entries · insertion
                  order
                </small>
                <pre tabIndex={0}>
                  {item.members
                    .map(([f, v], index) => {
                      const display = (b: string) => JSON.stringify(label(b));
                      if (item.type === "list")
                        return index + "  " + display(v);
                      if (item.type === "set") return display(f);
                      return display(f) + " → " + display(v);
                    })
                    .join("\n") || "First entry exceeds the preview limit."}
                </pre>
                {item.members.length === 128 && (item.count ?? 0) > 128 && (
                  <small>Preview capped at 128 entries</small>
                )}
              </>
            ) : value == null ? (
              <p>Internal state. Use OM.EXPLAIN in the CLI for metadata.</p>
            ) : (
              <>
                {!("Text" in views) && <small>Binary or partial UTF-8</small>}
                <pre tabIndex={0}>
                  {(views as Record<string, string>)[chosen] ||
                    "(empty string)"}
                </pre>
              </>
            )}
            {item.truncated && (
              <>
                <p>Preview truncated at {bytes(limit)}</p>
                {limit < 1048576 && (
                  <button className="outlined" onClick={() => more(limit * 4)}>
                    Load more
                  </button>
                )}
              </>
            )}
          </>
        )}
      </div>
    </aside>
  );
}
export default function Explorer({
  active,
  live,
  sample,
  diagnostics,
}: {
  active: boolean;
  live: boolean;
  sample?: Sample;
  diagnostics: boolean;
}) {
  const [q, search] = useState(""),
    [type, filter] = useState(""),
    [mode, change] = useState("Prefix"),
    [selected, pick] = useState<string | null>(null),
    [rows, set] = useState<Row[]>([]),
    [cursor, step] = useState("0"),
    [next, advance] = useState("0"),
    [error, fail] = useState(""),
    [nonce, refresh] = useState(0),
    [busy, wait] = useState(false),
    [paused, pause] = useState(false);
  const focus = useRef<HTMLElement | null>(null),
    at = active && live ? sample?.at : undefined;
  function close() {
    pick(null);
    requestAnimationFrame(() => {
      (focus.current?.isConnected
        ? focus.current
        : document.getElementById("query")
      )?.focus();
    });
  }
  useEffect(() => {
    function closeForSearch() {
      if (matchMedia("(max-width:900px)").matches) pick(null);
    }
    window.addEventListener("findKey", closeForSearch);
    function esc(e: KeyboardEvent) {
      if (
        active &&
        selected !== null &&
        e.key === "Escape" &&
        !document.querySelector("dialog[open]")
      )
        close();
    }
    document.addEventListener("keydown", esc);
    return () => {
      document.removeEventListener("keydown", esc);
      window.removeEventListener("findKey", closeForSearch);
    };
  }, [selected, active]);
  useEffect(() => {
    if (!active || paused || document.hidden) return;
    const c = new AbortController();
    const match =
      mode === "Prefix" ? q.replace(/[?*\[\]\\]/g, "\\$&") + "*" : q;
    const timer = setTimeout(
      async () => {
        wait(true);
        try {
          const r = await api<{ rows: Row[]; cursor: string }>(
            "scan",
            { cursor, match, type },
            c.signal,
          );
          if (!c.signal.aborted) {
            set(
              Array.from(new Map(r.rows.map((row) => [row.key, row])).values()),
            );
            advance(r.cursor);
            fail("");
          }
        } catch (e) {
          if (!c.signal.aborted) fail((e as Error).message);
        } finally {
          if (!c.signal.aborted) wait(false);
        }
      },
      q ? 170 : 0,
    );
    return () => {
      clearTimeout(timer);
      c.abort();
    };
  }, [active, paused, q, type, mode, cursor, nonce, at]);
  function reset() {
    step("0");
    pause(false);
    set([]);
    advance("0");
    refresh((n) => n + 1);
  }
  return (
    <div className={"explorer " + (selected !== null ? "selected" : "")}>
      <section className="list">
        <div className="title">
          <h1>Explorer</h1>
          <span className="count">{number(sample?.keys)} keys</span>
          <div className="grow" />
          <button
            className="outlined"
            onClick={() => {
              pause(false);
              refresh((n) => n + 1);
            }}
          >
            <RefreshCw />
            Refresh
          </button>
        </div>
        <div className="tools">
          <div className="field">
            <Search />
            <input
              id="query"
              aria-label="Search keys"
              placeholder={
                mode === "Prefix"
                  ? "Search keys by prefix"
                  : "Glob pattern, e.g. demo:*"
              }
              value={q}
              onChange={(e) => {
                search(e.target.value);
                reset();
              }}
            />
            {q ? (
              <button
                aria-label="Clear search"
                onClick={() => {
                  search("");
                  reset();
                }}
              >
                <X />
              </button>
            ) : (
              <kbd>/</kbd>
            )}
            <select
              title="Filter server-side, one page at a time"
              aria-label="Search mode"
              value={mode}
              onChange={(e) => {
                change(e.target.value);
                reset();
              }}
            >
              <option>Prefix</option>
              <option>Glob</option>
            </select>
          </div>
          <select
            title="Applies as each server page is scanned"
            aria-label="Filter type"
            value={type}
            onChange={(e) => {
              filter(e.target.value);
              reset();
            }}
          >
            <option value="">All types</option>
            {["string", "hash", "list", "set", "zset", "limiter"].map((t) => (
              <option key={t}>{t}</option>
            ))}
          </select>
        </div>
        <div className="sheet">
          <div
            className="scroll"
            tabIndex={0}
            aria-label="Scanned keys"
            role="region"
          >
            <table>
              <thead>
                <tr>
                  <th>Key</th>
                  <th>Type</th>
                  <th>Bytes</th>
                  <th>TTL</th>
                  <th>
                    <span className="sr-only">Inspect</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => (
                  <tr
                    key={r.key}
                    className={r.key === selected ? "chosen" : ""}
                    onClick={(e) => {
                      focus.current = e.currentTarget.querySelector("button");
                      pick(r.key);
                    }}
                  >
                    <td>
                      <button title={label(r.key)}>
                        <KeyRound />
                        <span>{label(r.key) || "(empty key)"}</span>
                      </button>
                    </td>
                    <td>
                      <Badge type={r.type} />
                    </td>
                    <td>{number(r.bytes)}</td>
                    <td className={r.pttl >= 0 && r.pttl < 60000 ? "soon" : ""}>
                      {ttl(r.pttl)}
                    </td>
                    <td>
                      <ChevronRight />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {error ? (
              <p role="alert">{error}</p>
            ) : (
              rows.length === 0 && (
                <div className="empty">
                  <Database />
                  <h2>
                    {busy
                      ? "Scanning…"
                      : next !== "0"
                        ? "No matches on this page"
                        : q || type || cursor !== "0"
                          ? "No matching keys"
                          : "No keys yet"}
                  </h2>
                  {next !== "0" ? (
                    <p>Continue scanning with Next.</p>
                  ) : q || type || cursor !== "0" ? (
                    <button
                      className="outlined"
                      onClick={() => {
                        filter("");
                        search("");
                        reset();
                      }}
                    >
                      Reset filters
                    </button>
                  ) : (
                    <>
                      <p>Write a key from the CLI to see it here.</p>
                      <code>
                        <FileCode2 />
                        SET demo:om:profile "Omkar Phapal" PX 30000
                      </code>
                    </>
                  )}
                </div>
              )
            )}
          </div>
          <footer>
            <span>
              {rows.length} rows ·{" "}
              {paused
                ? "Paused"
                : next === "0"
                  ? "Scan complete"
                  : "More to scan"}
            </span>
            <div className="grow" />
            {cursor !== "0" && <button onClick={reset}>First</button>}
            <button
              onClick={() => {
                pause(!paused);
                wait(false);
              }}
            >
              {paused ? "Resume" : "Pause"}
            </button>
            {next !== "0" && (
              <button
                onClick={() => {
                  pause(false);
                  step(next);
                }}
              >
                Next <ChevronRight />
              </button>
            )}
          </footer>
        </div>
      </section>
      {selected !== null && (
        <Inspector
          key={selected}
          id={selected}
          close={close}
          at={at}
          diagnostics={diagnostics}
        />
      )}
    </div>
  );
}

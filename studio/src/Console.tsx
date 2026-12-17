import { useState, useRef, useEffect } from "react";
import { api } from "./api";
import { ChevronsRight, SquareTerminal, X } from "lucide-react";
const commands = "PING ECHO GET TYPE TTL PTTL EXISTS STRLEN DBSIZE TIME".split(
  " ",
);
type Reply = { kind: string; result: unknown; elapsed: number };
export default function Console({
  active,
  close,
}: {
  active: boolean;
  close: () => void;
}) {
  const [line, set] = useState(""),
    [log, write] = useState<string[]>([]),
    [busy, wait] = useState(false);
  const history = useRef<string[]>([]),
    index = useRef(0),
    box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (box.current) box.current.scrollTop = box.current.scrollHeight;
  }, [log, active]);
  async function run() {
    if (!line.trim() || busy) return;
    set("");
    const args = (line.match(/"(?:[^"\\]|\\.)*"|'[^']*'|[^\s]+/g) ?? []).map(
      (v) => v.replace(/^(['"])(.*)\1$/, "$2"),
    );
    const op = args[0]?.toUpperCase();
    if (!commands.includes(op)) {
      write((l) => [
        ...l.slice(-39),
        "Permission denied · Read-only console. Allowed commands: " +
          commands.join(" "),
      ]);
      return;
    }
    if (op !== "ECHO") {
      history.current = [...history.current.slice(-49), line];
      index.current = history.current.length;
    }
    wait(true);
    try {
      const r = await api<Reply>("command", { args });
      write((l) => [
        ...l.slice(-39),
        op +
          "   " +
          r.kind +
          " · " +
          r.elapsed +
          " ms\n" +
          JSON.stringify(r.result),
      ]);
    } catch (e) {
      write((l) => [...l.slice(-39), (e as Error).message]);
    } finally {
      wait(false);
    }
  }
  return (
    <section aria-label="Command console" hidden={!active} className="console">
      <div className="bar">
        <h2>
          <SquareTerminal /> Console
        </h2>
        <button onClick={close} aria-label="Close console">
          <X />
        </button>
      </div>
      <div className="output" tabIndex={0} ref={box} role="log">
        {log.length === 0 ? (
          <small>Read-only · {commands.join("  ")} · Tab to complete</small>
        ) : (
          log.map((l, i) => <pre key={i}>{l}</pre>)
        )}
      </div>
      <form
        onSubmit={(e) => {
          e.preventDefault();
          run();
        }}
      >
        <ChevronsRight />
        <input
          id="command"
          aria-label="Command"
          autoComplete="off"
          placeholder="Enter a command"
          value={line}
          onChange={(e) => set(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Tab" && line && !e.shiftKey) {
              const op = commands.find((x) => x.startsWith(line.toUpperCase()));
              if (op) {
                set(op + " ");
                e.preventDefault();
              }
            }
            if (e.key === "ArrowUp" || e.key === "ArrowDown") {
              e.preventDefault();
              index.current = Math.max(
                0,
                Math.min(
                  history.current.length,
                  index.current + (e.key === "ArrowUp" ? -1 : 1),
                ),
              );
              set(history.current[index.current] ?? "");
            }
          }}
        />
        <button className="primary" disabled={busy}>
          Run
        </button>
      </form>
    </section>
  );
}

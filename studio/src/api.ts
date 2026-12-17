import { useState, useEffect } from "react";
export type Sample = {
  instanceId: string;
  at: number;
  ops: number;
  keys: number;
  clients: number;
  p99: number | null;
  p50: number | null;
  p95: number | null;
  samples: number;
  cpu: number | null;
  maxClients: number;
  budget: number;
  estimatedBytes: number;
  queued: number;
  gcMs: number;
  rx: number;
  tx: number;
  auth: boolean;
  policy: string;
  persistence: string;
  lastSave: number | null;
  aofBytes: number | null;
  slow: { at: number; ms: number; command: string }[] | null;
  heap: number;
  bytes: number;
  expired: number;
  evicted: number;
  hits: number;
  misses: number;
};
export type Session = {
  instanceId: string;
  csrf: string;
  permission: string;
  db: number;
  diagnostics: boolean;
  serverPort?: number;
};
let token = "";
export async function api<T>(
  route: string,
  body?: object,
  signal?: AbortSignal,
): Promise<T> {
  const r = await fetch("/api/v1/" + route, {
    cache: "no-store",
    method: body ? "POST" : "GET",
    headers: body
      ? { "Content-Type": "application/json", "X-CSRF-Token": token }
      : {},
    body: JSON.stringify(body),
    signal: signal ?? AbortSignal.timeout(8000),
  });
  const data = await r.json();
  if (r.status === 401 && route !== "session")
    window.dispatchEvent(new Event("locked"));
  if (!r.ok) throw Error(data.error || r.statusText);
  if (data.csrf) token = data.csrf;
  return data;
}
export function useStream(id: string) {
  const [samples, set] = useState<Sample[]>([]),
    [live, online] = useState(false);
  useEffect(() => {
    let stream: EventSource,
      timer: number,
      timeout: number,
      wait = 500,
      stopped = false;
    function disconnect() {
      stream?.close();
      clearTimeout(timeout);
      clearTimeout(timer);
      online(false);
    }
    function retry() {
      disconnect();
      if (!stopped && !document.hidden) {
        timer = window.setTimeout(connect, wait + 300 * Math.random());
        wait = Math.min(15000, wait * 2);
      }
    }
    function connect() {
      disconnect();
      if (stopped || document.hidden) return;
      if (wait > 500) api("status").catch(() => {});
      stream = new EventSource("/api/v1/events");
      timeout = window.setTimeout(retry, 5000);
      stream.onerror = retry;
      stream.onmessage = (e) => {
        const m: Sample = JSON.parse(e.data);
        if (m.instanceId !== id) {
          window.location.reload();
          return;
        }
        clearTimeout(timeout);
        timeout = window.setTimeout(retry, 5000);
        online(true);
        wait = 500;
        set((s) => (s.at(-1)?.at === m.at ? s : [...s.slice(-299), m]));
      };
    }
    connect();
    document.addEventListener("visibilitychange", connect);
    window.addEventListener("pagehide", disconnect);
    return () => {
      stopped = true;
      disconnect();
      document.removeEventListener("visibilitychange", connect);
      window.removeEventListener("pagehide", disconnect);
    };
  }, [id]);
  return { samples, live };
}
export const clock = (at: number) => new Date(at).toLocaleTimeString("en-GB");
export const bytes = (n: number) =>
  n == null
    ? "Unavailable"
    : n >= 1048576
      ? (n / 1048576).toFixed(2) + " MiB"
      : n >= 1024
        ? (n / 1024).toFixed(1) + " KiB"
        : n + " B";
export const number = (n?: number) =>
  n == null ? "—" : n.toLocaleString("en-US");
export const raw = (s: string) =>
  Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
export function decode(s: string) {
  try {
    return new TextDecoder("utf-8", { fatal: true, ignoreBOM: true }).decode(
      raw(s),
    );
  } catch {
    return null;
  }
}

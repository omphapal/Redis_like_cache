import { Sample, bytes, clock, number } from "./api";
import { Activity, HardDrive, Network, Lightbulb, Timer } from "lucide-react";

function us(n: number | null) {
  return n == null ? "Unavailable" : n.toFixed(2) + " µs";
}
export default function Insights({ last: m }: { last?: Sample }) {
  if (!m) return <p>Waiting for a sample…</p>;
  const reads = m.hits + m.misses;
  const tips: string[] = [];
  if (m.estimatedBytes >= m.budget * 0.8)
    tips.push(
      "Over 80% of the dataset budget is in use. Check large values and shorten TTLs before increasing memory.",
    );
  if (m.clients >= m.maxClients * 0.8)
    tips.push(
      "At least 80% of client slots are occupied. Reuse connections and check idle pools.",
    );
  if (m.queued >= 1048576)
    tips.push(
      "At least 1 MiB is waiting to be sent. Check slow readers and reduce pipeline depth.",
    );
  if (reads >= 100 && m.hits / reads < 0.5)
    tips.push(
      "Fewer than half of the last " +
        number(reads) +
        " recorded reads found a value. Check key prefixes and expiry settings.",
    );
  if (m.p99 != null && m.samples >= 100 && m.p99 >= 5000)
    tips.push(
      "P99 exceeded 5 ms. Check slow commands and synchronous writes to disk.",
    );
  if (m.aofBytes != null && m.aofBytes > m.budget * 2)
    tips.push(
      "The journal exceeds twice the dataset budget. Schedule SAVE in a quiet period to compact it.",
    );
  const blocks = [
    {
      icon: Activity,
      name: "Execution",
      rows: [
        ["P50 / P95", us(m.p50) + " / " + us(m.p95)],
        ["P99", us(m.p99)],
        ["Sampled commands", number(m.samples)],
        [
          "Hit ratio",
          reads ? ((m.hits / reads) * 100).toFixed(1) + "%" : "Unavailable",
        ],
        ["Process CPU", m.cpu == null ? "Unavailable" : m.cpu.toFixed(1) + "%"],
        ["Total GC time", number(m.gcMs) + " ms"],
      ],
    },
    {
      icon: HardDrive,
      name: "Storage",
      rows: [
        [
          "Estimated dataset",
          bytes(m.estimatedBytes) + " of " + bytes(m.budget),
        ],
        ["Eviction policy", m.policy],
        ["Durability", m.persistence],
        ["AOF size", m.aofBytes == null ? "Unavailable" : bytes(m.aofBytes)],
        ["Last manual save", m.lastSave ? clock(m.lastSave) : "None this run"],
        ["JVM heap", bytes(m.heap)],
      ],
    },
    {
      icon: Network,
      name: "Connections",
      rows: [
        ["Open sockets", m.clients + " of " + m.maxClients],
        ["RESP authentication", m.auth ? "Required" : "Off"],
        ["Received", bytes(m.rx)],
        ["Sent", bytes(m.tx)],
        ["Waiting to send", bytes(m.queued)],
        ["Interface", "127.0.0.1"],
      ],
    },
  ];
  return (
    <section className="overview insights">
      <div className="bar">
        <h1>Insights</h1>
        <small>Sampled {clock(m.at)}</small>
      </div>
      <p>
        Latency covers the latest sampling interval. Traffic, hit ratio and
        garbage collection totals cover this server run.
      </p>
      <div className="readouts">
        {blocks.map(({ icon: Icon, name, rows }) => (
          <article key={name}>
            <h2>
              <Icon />
              {name}
            </h2>
            <dl>
              {rows.map(([k, v]) => (
                <div key={k}>
                  <dt>{k}</dt>
                  <dd>{v}</dd>
                </div>
              ))}
            </dl>
          </article>
        ))}
      </div>
      <article>
        <h2>
          <Lightbulb />
          Performance advisor
        </h2>
        {tips.length ? (
          tips.map((t) => <p key={t}>{t}</p>)
        ) : (
          <p>No thresholds crossed in this sample.</p>
        )}
        <details>
          <summary>How recommendations work</summary>
          <p>
            Checks cover memory and connections at 80%, 1 MiB queued, a hit
            ratio below 50% after 100 reads, P99 of at least 5 ms after 100
            commands, and an AOF over twice the memory budget.
          </p>
        </details>
      </article>
      <article>
        <h2>
          <Timer />
          Slow commands
        </h2>
        <p>
          Most recent 24 executions taking at least 5 ms. Arguments are
          excluded.
        </p>
        {m.slow == null ? (
          <p>Start with --diagnostics to collect timings.</p>
        ) : m.slow.length ? (
          <dl>
            {m.slow.map((s, i) => (
              <div key={i}>
                <dt>
                  {clock(s.at)} · {s.command}
                </dt>
                <dd>{s.ms.toFixed(2)} ms</dd>
              </div>
            ))}
          </dl>
        ) : (
          <p>No slow commands recorded.</p>
        )}
      </article>
    </section>
  );
}

import { useRef, useEffect, useState } from "react";
import uPlot from "uplot";
import "uplot/dist/uPlot.min.css";
import { Sample, clock, number, bytes } from "./api";
type Metric = "ops" | "p99" | "heap";
function Chart({
  data,
  name,
  dark,
}: {
  data: Sample[];
  name: Metric;
  dark: boolean;
}) {
  const el = useRef<HTMLDivElement>(null),
    plot = useRef<uPlot | null>(null);
  useEffect(() => {
    const node = el.current!,
      stroke = dark ? "#c6d6de" : "#495b69",
      color = dark ? "#77e4cc" : "#006b61",
      axis = {
        stroke,
        font: "12px sans-serif",
        grid: { stroke: dark ? "#334550" : "#e8edf1" },
        ticks: { show: false },
      };
    const g = new uPlot(
      {
        width: node.clientWidth,
        height: 122,
        legend: { show: false },
        cursor: { show: false },
        axes: [
          {
            ...axis,
            size: 24,
            values: (_, v) => v.map((x) => clock(x * 1000)),
            space: 78,
          },
          { ...axis, size: 60 },
        ],
        series: [{}, { stroke: color, fill: color + "14", width: 2 }],
      },
      [[], []],
      node,
    );
    plot.current = g;
    const observer = new ResizeObserver(() =>
      g.setSize({ width: node.clientWidth, height: 122 }),
    );
    observer.observe(node);
    return () => {
      observer.disconnect();
      g.destroy();
    };
  }, [dark]);
  useEffect(() => {
    const x: number[] = [],
      y: (number | null)[] = [];
    for (const d of data) {
      if (d.at / 1000 - (x.at(-1) ?? d.at / 1000) > 1.8) {
        x.push(d.at / 1000 - 1);
        y.push(null);
      }
      x.push(d.at / 1000);
      y.push(name === "heap" ? d.heap / 1048576 : d[name]);
    }
    plot.current?.setData([x, y]);
  }, [data, name]);
  return <div ref={el} aria-hidden="true" />;
}
export default function Overview({
  samples,
  dark,
}: {
  samples: Sample[];
  dark: boolean;
}) {
  const [range, choose] = useState(60),
    last = samples.at(-1);
  if (!last) return <p>Waiting for samples…</p>;
  const data = samples.filter((d) => last.at - d.at < range * 1000);
  return (
    <section className="overview">
      <div className="bar">
        <h1>Overview</h1>
        <select
          aria-label="Time range"
          value={range}
          onChange={(e) => choose(+e.target.value)}
        >
          {[30, 60, 300].map((n) => (
            <option value={n} key={n}>
              Last {n} s
            </option>
          ))}
        </select>
      </div>
      <p>
        {data.length} samples · {number(last.keys)} keys · {bytes(last.bytes)}{" "}
        payload · {number(last.clients)} clients · {number(last.hits)} hits ·{" "}
        {number(last.misses)} misses · {number(last.expired)} expired ·{" "}
        {number(last.evicted)} evicted
      </p>
      {(["ops", "p99", "heap"] as const).map((name) => (
        <article key={name}>
          <div className="bar">
            <h2>
              {
                {
                  ops: "Throughput (ops/s)",
                  p99: "P99 latency (µs)",
                  heap: "JVM heap (MiB)",
                }[name]
              }
            </h2>
            <strong>
              {name === "heap"
                ? bytes(last.heap)
                : (last[name] ?? "Unavailable")}
            </strong>
          </div>
          <Chart name={name} data={data} dark={dark} />
        </article>
      ))}
      <details>
        <summary>Sample details</summary>
        {data.map((d) => (
          <p key={d.at}>
            {clock(d.at)} · {d.ops} ops/s ·{" "}
            {d.p99 == null ? "P99 unavailable" : d.p99 + " µs"} ·{" "}
            {bytes(d.heap)} heap
          </p>
        ))}
      </details>
    </section>
  );
}

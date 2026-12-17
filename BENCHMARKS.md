# Measurements and limits

Results are local observations on a shared Debian 13 x86-64 host with AMD EPYC 9V74, nine visible processors and unavailable CPU quota. OpenJDK 25.0.2. No claim of a speed advantage over Redis or Valkey.

## Mixed loopback workload

Run `benchmark.cmd 10000 2 8` or `./benchmark.sh 10000 2 8`. It creates a private server on an OS-selected port in the benchmark JVM. No connection to an existing database. The arguments are key count (100–100,000), concurrent clients (1–64) and pipeline depth (1–64).

With -Xms64m -Xmx384m, no durability, 10,000 keys, 32-byte values, two clients and depth eight, the seeded mix was approximately 90% GET and 10% SET. One 4,992-operation warmup preceded three runs of 24,992 requests. All replies were checked for type and length or success. See [raw results](docs/mixed-workload.txt).

| Run | Operations/s | Median batch µs | P95 batch µs | P99 batch µs |
|---|---:|---:|---:|---:|
| 1 | 114,989 | 116.0 | 212.7 | 299.8 |
| 2 | 129,363 | 104.8 | 200.2 | 315.9 |
| 3 | 154,463 | 87.5 | 155.5 | 227.9 |

The client and server share GC and JIT. The run-to-run growth suggests further warmup is needed. These short measurements do not establish sustained throughput. The latency unit is one whole pipeline batch.

## Studio with 100,000 keys

The [initial series](docs/browser.md) showed large variation. A [repeat on the release build](docs/studio-load-release.jsonl) used the same 32-byte values, single client, one GET per round trip, two-second warmup (65,536 responses), -Xmx384m, diagnostics on and no persistence. The harness now reads Content-Length at response time, avoiding a race with Chromium discarding an earlier scan response.

| Trial | Studio | Server P99 µs | Wire P99 µs | First rows ms |
|---|---|---:|---:|---:|
| 1 | Closed | 1.902 | 90.242 | — |
| 2 | Open | 2.333 | 86.527 | 282.4 |
| 3 | Open | 2.483 | 97.013 | 326.9 |
| 4 | Closed | 2.283 | 89.331 | — |
| 5 | Closed | 2.383 | 115.880 | — |
| 6 | Open | 3.665 | 102.060 | 254.9 |

The page rendered 128 data rows and fetched 9,876 bytes on the first scan. Retained JS heap ranged from 4,296,140 to 4,313,528 bytes. Median sampled server P99 rose from 2.283 to 2.483 µs (about 8.8%). **The observed change exceeded the 5% target.** Three short runs and imperfect sample alignment do not establish the underlying overhead. Repeat with longer aligned runs and controlled CPU scheduling.

## Embedded

[JMH setup and results](docs/research.md) and [raw output](docs/jmh-results.json) compare direct sequential reads with ConcurrentHashMap and Caffeine. OmCache allocated more and was slower on both tested sizes. The experiment includes string encoding and response copying. Profiling those allocations is the next optimization step.

For an optional JFR and GC run use the following command in a private working directory. Keep captures out of version control.

```cmd
java -Xms64m -Xmx384m -XX:StartFlightRecording=filename=profile.jfr,settings=profile -Xlog:gc:file=gc.log -jar dist\omcache-server.jar benchmark 10000 2 8
```

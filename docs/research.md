# Engineering references and reproduction

Public files reviewed on 2026-12-17. The listed revisions identify the sources consulted. External projects are references and optional test dependencies only. The UI guidance was read manually. No external agent skills were installed. The implemented checks are listed below. Browser outcomes belong in the browser report.

| Repository, revision and license | Exact paths | Engineering question, choice and verification |
|---|---|---|
| [Redis 7.2.7](https://github.com/redis/redis/tree/7.2.7), BSD-3-Clause at this tag | `src/t_string.c`, `COPYING` | How should SET options interact and what state survives integer overflow? Reject conflicting NX/XX and invalid TTL, preserve the prior bytes on overflow and retain expiration only when requested. Compare GET and PTTL after mutations in `tests/differential.py`. |
| [Valkey 8.0.2](https://github.com/valkey-io/valkey/tree/8.0.2), BSD-3-Clause | `tests/unit/expire.tcl`, `COPYING` | How can expiration tests tolerate clock drift? Separate exact absent and persistent sentinels from a bounded live TTL and poll for removal. Run the same comparison independently with Valkey. |
| [Lettuce](https://github.com/redis/lettuce/tree/c698d50f5c8ffc60b1d9ee58c45720d3648a19eb), MIT | `src/main/java/io/lettuce/core/ClientOptions.java` | Which settings isolate RESP2 activation and recovery? Explicitly enable activation PING and reconnect. `tests/LettuceSmoke.java` checks ordered futures and a new connection after restart. Automatic RESP3 negotiation remains unverified. |
| [Caffeine](https://github.com/ben-manes/caffeine/tree/b56fc9b48e177b94862737306105cbd6ede18cc0), Apache-2.0 | `caffeine/src/main/java/com/github/benmanes/caffeine/cache/BoundedLocalCache.java` | Is an admission window warranted? Its size depends on popularity changes. Defer TinyLFU until a skewed workload demonstrates hit-rate benefits. `tests/jmh/LocalReads.java` compares no-pressure reads only. |
| [JMH](https://github.com/openjdk/jmh/tree/a194eead0136bb66e5e59e4fdb2e18543e730929), GPL-2.0 with Classpath exception | `jmh-samples/src/main/java/org/openjdk/jmh/samples/JMHSample_35_Profilers.java` | How can we identify allocation hot spots? Use separate forks, warmup, a returned result consumed by JMH and GC profiling. See the embedded measurements below. |
| [jcstress](https://github.com/openjdk/jcstress/tree/1d143cbd430f4cca63a8f0c8c1fad3aabc065421), GPL-2.0 | `README.md` | When to test memory-model outcomes? Keep core mutations on a single owner. Before adopting concurrent shards, add an actor test allowing either write order but forbidding torn payload and expiration pairs. No jcstress run yet. |
| [Anthropic skills](https://github.com/anthropics/skills/tree/c82f95bc9d46711013adb11f692bcd915f559ce0), both Apache-2.0 | `skills/frontend-design/SKILL.md`, `skills/webapp-testing/SKILL.md` and sibling `LICENSE.txt` files | How should a developer orient themselves? Use a dense table and separate inspection area. In `tests/browser.py` wait for rendered controls and Live status because SSE intentionally keeps a request open. |
| [Vercel agent skills](https://github.com/vercel-labs/agent-skills/tree/18e8440f8e9eebe072fe1617bf19af957e942a97), React MIT, web checklist license unspecified | `skills/react-best-practices/SKILL.md`, `skills/web-design-guidelines/SKILL.md`, `skills/web-design-guidelines/references/command.md` | How to bound rendering and preserve keyboard access? Cancel stale queries, page rows, label controls and restore focus. Verify through the Studio production build, `tests/browser.py` and `tests/studio_load.py`. |
| [RedisInsight](https://github.com/redis/RedisInsight/tree/e57483199dd6289c26917bbc987f06fa4c08af5b), SSPL-1.0 | `README.md`, `redisinsight/ui/src/pages/browser/BrowserPage.tsx`, `LICENSE` | How to preserve a search during inspection? Keep list state independent of selection. Use an original read-only inspector until conflict and TTL safeguards exist. Browser tests search a unique key, open it and observe expiry. |
| [TanStack Virtual](https://github.com/TanStack/virtual/tree/152e9cc944e795ab621159f39f93aef9d1a38c1f), MIT | `packages/virtual-core/src/index.ts` | Is overscan necessary? Bound one cursor page at a time and use stable binary-key identities instead of managing recycled elements. Check DOM count in `tests/studio_load.py` and keyboard flow in `tests/browser.py`. |
| [Radix](https://github.com/radix-ui/primitives/tree/3c6720f26f784c0136162a41419627d0bf7ca6fa), MIT | `packages/react/dialog/src/dialog.tsx` | Where should focus go on dismissal? Restore the opener where possible. Test slash, Ctrl+K and Escape in `tests/browser.py`. |
| [Apache ECharts](https://github.com/apache/echarts/tree/51b1f214ab522b2737f2833b43a55b42fa219dc2), Apache-2.0 | `src/echarts.all.ts` | Which modules are needed? Three line plots use a single range and sample time vector. Studio uses uPlot with a shared range control, avoiding a full chart catalog. Inspect Overview captures in the browser tests. |
| [Playwright](https://github.com/microsoft/playwright/tree/d4b2d94168e1ccf49a2e1105cef3f2fec7f342a0), Apache-2.0 | `docs/src/trace-viewer-intro-js.md` | How to diagnose a race? Keep trace artifacts private and use snapshots alongside locators. See `tests/studio_fixture.py` and `tests/browser.py`. |
| [axe-core](https://github.com/dequelabs/axe-core/tree/2c38c3e16dc302b228424e60f42b3e8fa34c43ce), MPL-2.0 | `doc/API.md` | How much can automation check? Run axe on selected states via AXE_JS, examine violations and separately exercise focus and keyboard controls. Passing automated checks alone cannot establish accessibility compliance. |

## Socket compatibility

On Linux x86-64, JDK 25.0.2 with a 256 MiB maximum heap, one loopback client, RESP2, no persistence. Functional comparisons only, with no timing or throughput conclusions. Each run starts fresh child JVMs and reference servers in temporary directories. The comparison script uses redis-py 5.2.1 and additionally checks PING with the specified redis-cli. Reference binaries were built with GNU Make, MALLOC=libc, BUILD_TLS=no and OPTIMIZATION=-O1.

| Source archive | SHA-256 | Result |
|---|---|---|
| [Redis 7.2.7](https://download.redis.io/releases/redis-7.2.7.tar.gz) | `72c081e3b8cfae7144273d26d76736f08319000af46c01515cad5d29765cead5` | 572 comparisons, zero mismatches |
| [Valkey 8.0.2](https://codeload.github.com/valkey-io/valkey/tar.gz/refs/tags/8.0.2) | `e052c45b3cbe512e24fdfdc3fd337f9f5e4b8f8b8713f349ba867b829c8ff11a` | 572 comparisons, zero mismatches |

Each sequence includes 500 seeded operations (74123), binary values and keys, conditional writes, invalid options, signed overflow, expiry, basic collection and bitmap operations, ordered pipelining, reconnect and complete cursor traversal. Normalize errors to WRONGTYPE versus other command error, live TTL to an interval, and SCAN to a set. The redis-py decoder merges bulk and simple strings into Python bytes. Protocol-level differences outside these checks can remain.

From the project root, with the test binaries on disk, use a local virtual environment.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install redis==5.2.1
.venv/bin/python tests/differential.py --redis /path/to/redis-server --cli /path/to/redis-cli --valkey /path/to/valkey-server
```

## Optional Java tools

The tools use separate classpaths. Lettuce 6.5.5.RELEASE, Netty 4.1.118.Final and Reactor Core 3.6.6 passed activation with forced RESP2, a three-command pipeline, and automatic reconnect after the child JVM restarted. JDK 25 reported deprecated Unsafe access in Netty and JMH. No external runtime libraries are needed by the database.

For Linux and JDK 25 with Maven, from the root after building the server, the following commands resolve test dependencies and run the standalone tools. The test run here used the same pinned jars downloaded from Maven Central with an explicit classpath. Windows uses a semicolon classpath separator. Include embedded, core and protocol classes from the reactor.

```sh
mvn -f tests/tools-pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies
mkdir -p tests/target/classes
CP="tests/target/classes:tests/target/dependency/*:omcache-embedded/target/classes:omcache-core/target/classes:omcache-protocol/target/classes"
javac -proc:full -cp "$CP" -d tests/target/classes tests/LettuceSmoke.java tests/jmh/LocalReads.java
java -cp "$CP" LettuceSmoke dist/omcache-server.jar
java -cp "$CP" org.openjdk.jmh.Main LocalReads -prof gc -f 2 -wi 2 -w 500ms -i 3 -r 500ms -rf json -rff tests/target/results.json
```

## Embedded measurements

[Raw JMH output](jmh-results.json) with the local executable path normalized. Measured on shared Linux 6.18.64 x86-64, AMD EPYC 9V74, nine CPUs reported by nproc, CPU quota unavailable. OpenJDK 25.0.2, JMH 1.37, Caffeine 3.2.0, one reader, two forks with 256 MiB fixed heap, two half-second warmups and three half-second measurements per fork. No TCP, persistence, expiry or eviction. Sequential hits across the full dataset with precomputed equal String keys, values consisting of decimal index and 11 ASCII letters. Each cell reports mean nanoseconds per read ± JMH error across the six samples.

| Keys | ConcurrentHashMap | Caffeine unbounded | OmCache embedded | OmCache bytes allocated per read |
|---:|---:|---:|---:|---:|
| 10,000 | 13.29 ± 3.94 | 14.93 ± 3.61 | 162.94 ± 98.95 | 288.01 |
| 100,000 | 51.70 ± 20.98 | 63.96 ± 13.50 | 605.68 ± 347.99 | 302.43 |

The embedded API is slower in this short run. Its UTF-8 conversion and command dispatch are candidates for profiling. The other APIs can return object references directly. Investigate allocation with JFR and repeat on a quiet host before making optimization decisions. This experiment says nothing about network performance, expiration or cache hit rates.

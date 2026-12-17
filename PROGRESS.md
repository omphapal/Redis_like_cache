Baseline 2026-12-17. Empty workspace, no prior tests or repository. Linux with JRE 21 only, Node, Chromium. First gate in docs/master.md. API agreed in docs/API.md.

## Checkpoint 1 • runnable loopback build

JDK 25.0.2, Maven 3.9.11 wrapper offline verify passed after priming dependencies with Maven. Studio npm test passed. Java SDK and embedded examples ran. Real Chromium smoke reached expiry and uncovered a locale crash in Overview and console accessibility issues. Fixed, rerun underway. Redis and Valkey normalized command comparisons matched 572 cases per engine. Independent Lettuce RESP2 checks passed. Next gate is recovery of a complete atomic write after a torn journal tail.

## Checkpoint 2 • persistence, developer tools and observability

Resumed the original tree. Maven verification, npm lint/typecheck/build and independent Chromium checks passed after restoring JDK 25.0.2. Journal tests include checksum failure, torn writes and save rotation. Snapshot and forced journal commits are synchronous. The server now supports bounded MULTI, WATCH, optional AUTH, subscriptions and OM.LIMIT. Insights shows actual samples, redacted slow commands and rule thresholds. The next checks exercise key history, collection previews, force-kill recovery, authenticated clients and clean extraction.

## Checkpoint 3 • local developer release 0.1.0

- Phase 1 passes the CLI-to-Studio 30-second gate, real expiry, replacement, protocol and concurrency checks. Six Maven modules plus an optional Spring starter. JDK 25 server and bundled dashboard.
- Phases 2–3 cover a custom incremental heap table, deadline index, estimated memory budgets and six policies. Strings, numerics, lists, sets, hashes, sorted sets, bitmaps and bounded scans are available in the forms in COMMANDS.md. Specialized structures and remaining Redis options are open.
- Phase 4 has synchronous snapshots, locked generation-specific forced AOF batches, tail recovery and bounded transactions. Compaction runs on SAVE. Background save, every-second sync, disk-full and prolonged power-loss tests remain.
- Phase 5 has bounded NIO, pipelining, backpressure and measured benchmarks. Execution is still single-owner. There is no off-heap or clustered storage. The observed Studio P99 increase exceeded 5% in the latest short series.
- Phases 6–7 include embedded loading, client SDK, CLI, Spring Boot, direct and pattern pub/sub, four admission modes, per-key history and a threshold advisor. Streams, namespaces and a streaming SDK are open.
- Phase 8 has loopback-only listeners, optional RESP password, a one-time Studio session, CSRF and read-only permissions. Writes use CLI or SDK. Version-checked browser drafts, granular ACLs, TLS and audit trails remain.
- Phase 9 is pending. There is no replication, failover or distributed cluster. Phase 10 includes source and runtime packaging, a CI definition, docs, real tests, source comparisons and measurement tools. Hosted CI, Windows 11 and container runs have not been performed. No license has been selected.

### Resume checks

Read docs/master.md and inspect the actual tree. Run ./build.sh, python tests/release.py, python tests/demo.py and python tests/browser.py. The latest Linux runs passed 41 main Java tests, two optional Spring tests, the 30-second gate, recovery after force-kill and the browser suite. See docs/verification.md. Repeat the reference checks from docs/research.md after changing command semantics.

The next unmet measurable gate is Studio's P99 overhead. Align the GET benchmark to complete sample windows, collect longer randomized paired trials and profile allocations before changing the hot path. Next platform check is native Windows build and recovery on a private NTFS directory. Preserve the green local behavior while adding the remaining phases in ROADMAP.md.

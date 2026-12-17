# Release verification · 17 December 2026

Linux x86-64, Java 25.0.2 and Maven wrapper 3.9.11. The Windows scripts and CI definition are provided for follow-up execution. No Windows or Docker execution is claimed.

| Check | Result |
|---|---|
| Maven main reactor | 41 tests passed. Protocol 3, engine 8, limiter 1, history and previews 2, client 3, CLI 2, embedded 4, network 7, journal 6, dashboard 5 |
| Spring Boot | Two tests passed with the annotated example in embedded mode and rerun with a dedicated loopback instance |
| Core and wire | Randomized 25,000-operation comparison, fake clock, integer overflow, split-at-every-byte frames, malformed disconnect, 12 concurrent writers with 6,000 increments, slow-reader isolation and half-closed 256-PING pipeline |
| Recovery | Six journal tests. The executable release check forced a process kill following acknowledged EXEC, appended a short tail and verified authorized recovery, deadlines and persisted limiter state |
| Studio | ESLint, TypeScript and production build passed. Chromium 138 exercised Explorer, Overview, Insights and Console. Nine axe audits, both themes, mobile and desktop, approximate 200% layout, read-only errors, reconnection, inert HTML, binary bytes, previews and filter controls |
| End-to-end | A real CLI wrote a unique key with PX 30000. Studio showed the text and exact hex then the observed expiry. GET returned null and PTTL returned -2. A replacement survived |
| Reference engines | Zero mismatches for 572 normalized comparisons each against Redis 7.2.7 and Valkey 8.0.2. Lettuce RESP2 activation, pipelining and reconnection passed |
| Load | Two completed 100,000-key series, plus a run interrupted by a browser response-body race. Fixed the measurement harness. The 5% target remains unmet in the release observations |

[Browser evidence](browser.md) · [Research](research.md) · [Measured limits](../BENCHMARKS.md) · [Insights screenshot](screenshots/insights-light-1366.png)

Coverage gaps include long-running pressure, disk-full injection, Windows filesystem behavior, native zoom and screen readers, TLS endpoints, other browsers, production hardening and distributed failure modes. A passing subset does not prove universal client compatibility.

# Studio verification

Run from the repository root after building the executable distribution. The browser suite launches a new Java process in a temporary directory, opens two free loopback ports and terminates the process at teardown. It never accepts a target address. Use Python 3.12, Playwright and Chromium. Optional axe checks require the local axe-core script.

```sh
python -m pip install playwright
python -m playwright install chromium
npm install --prefix .qa --ignore-scripts --no-save axe-core@4.10.3
AXE_JS=.qa/node_modules/axe-core/axe.min.js python tests/browser.py
python tests/studio_load.py
```

Set CHROMIUM to use an existing Chromium executable. SCREEN_DIR selects a private output directory. Traces on failure contain authenticated traffic and must stay private. The scripts discard successful traces. Screenshots in this document contain only disposable test data.

## Browser checks

Linux x86-64, Chromium 138.0.7204.0 headless, Python Playwright 1.62.0 and axe-core 4.10.3. The Playwright CDN was unavailable here. The run used the browser binary from @sparticuz/chromium 138.0.2. An earlier run exposed a locale exception in Overview under en-US@posix and axe findings for an empty column header, a missing console landmark and a scrollable log without a focus target.

The suite begins with an empty database, injects a failure into the first SSE connection and waits for live data after reconnection. It checks unauthenticated status, single-use code replay, forbidden SET, missing CSRF and cross-origin requests. A real socket writes a uniquely named key with a 4500 ms TTL. The test finds its text and hex, then waits for the server-reported expiration and row removal. Other cases cover the slash shortcut, palette open and escape, restored focus, inert HTML, binary data, collection previews, Insights, a 4096-byte preview expanded to 9999 bytes, JSON formatting, console rejection and PING.

Both themes are captured at 1366 × 768, 1920 × 1080 and 390 × 844. A 683 × 384 viewport with device scale factor 2 approximates desktop 200% zoom. It does not test native browser zoom controls. Each capture checks for page overflow. The automated accessibility pass covers the empty page and the four populated desktop views. Screen readers, Windows and other browser engines still require independent review.

The rebuilt server passed all functional assertions and nine axe audits. Visual review of both themes at all four viewport sizes found no page overflow or overlapping labels in the captured states. The short viewport requires vertical scrolling in the inspector and Overview.

[Explorer](screenshots/inspector-light-1366.png) · [Expiration evidence](screenshots/expiration.png) · [Overview](screenshots/overview-dark-1920.png) · [Console](screenshots/console-light-1366.png) · [Narrow layout](screenshots/list-dark-390.png)

## Exploratory load test

[Raw measurements](studio-load.jsonl) from a separate disposable server, OpenJDK 25.0.2, -Xmx384m, diagnostics enabled, no persistence, Debian 13, shared AMD EPYC 9V74 with nine CPUs visible. CPU quota unavailable. One Python client issues sequential loopback TCP GETs with TCP_NODELAY and pipeline depth one. The script writes 100,000 distinct string keys in batches up to 128 with 32-byte values. Reads repeat the same 1024 uniformly sampled indices from seed 9401. Two seconds of warmup produced 57,344 verified responses. Each measurement runs for at least 1.25 seconds, stopping at a 1024-request boundary. Closed means no Studio tab, with the HTTP server still enabled. Open means a freshly loaded authenticated Explorer at 1366 × 768. No reference database was used.

| Trial | Studio | GET/s | Server p99 µs | Client p99 µs | First visible row ms | JS heap after GC, bytes |
|---|---|---:|---:|---:|---:|---:|
| 1 | Closed | 31,387 | 2.684 | 85.165 | — | — |
| 2 | Open | 28,558 | 92.906 | 148.228 | 323.8 | 4,293,020 |
| 3 | Open | 26,748 | 25.908 | 197.480 | 282.8 | 4,331,140 |
| 4 | Closed | 25,195 | 32.768 | 194.015 | — | — |
| 5 | Closed | 21,691 | 139.195 | 311.868 | — | — |
| 6 | Open | 17,565 | 24.066 | 497.070 | 438.3 | 4,292,188 |

Every open sample rendered 128 body rows. The first uncompressed scan response body was 9,876 bytes. First-row timing includes navigation and Playwright detection. Heap covers the JavaScript isolate after forced collection. Client p99 covers the trial's round trips. Server p99 is the latest one-second sample of execution time and its boundaries can straddle trials. Every reply was verified. The wide variation even between closed runs and the throughput drift prevent a reliable conclusion on the 5% overhead target. Repeat with longer steady-state windows on a quiet host and align samples before making performance claims.

## Verification sources

Public repository documentation was consulted manually. No remote skills or scripts were installed.

| Repository and revision | File and license | Question, decision and local evidence |
|---|---|---|
| anthropics/skills c82f95bc9d46711013adb11f692bcd915f559ce0 | skills/webapp-testing/SKILL.md, Apache-2.0 per accompanying LICENSE.txt | How should tests interact with dynamic screens? Use Python Playwright and semantic selectors. Wait for visible states because the event stream stays open. See tests/browser.py. |
| microsoft/playwright d4b2d94168e1ccf49a2e1105cef3f2fec7f342a0 | README.md, Apache-2.0 | How can a UI failure be investigated? Record traces after login and retain only on failure. The initial Overview failure produced a local trace. |
| dequelabs/axe-core 2c38c3e16dc302b228424e60f42b3e8fa34c43ce | README.md, MPL-2.0 | How can accessibility be checked in functional tests? Inject axe only into the test browser and audit populated states. The checks surfaced landmark and focus issues missed in the empty state. |

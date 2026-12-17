# Studio API v1

All paths are under `/api/v1/` at the exact address printed on launch. The server accepts same-origin JSON POST requests with a maximum 64 KiB body. Use UTF-8. The JSON envelope contains requestId, instanceId and at in epoch milliseconds. Failures carry error and code. A missing session returns 401. Forbidden writes and invalid CSRF checks return 403. The UI drops stale requests and reconnects to events with backoff.

| Method and path | Input | Output |
|---|---|---|
| POST session | `{"code":"…"}` | Single-use exchange. Sets HttpOnly SameSite=Strict session cookie and returns csrf |
| GET status | Session cookie | Current sample plus db, serverPort, permission, diagnostics and csrf |
| GET metrics | Session cookie | Latest aggregate sample |
| GET events | Session cookie | One default SSE event per second. At most four streams |
| POST scan | `{"cursor":"0","match":"demo:*","type":""}` | Opaque cursor and rows with base64 key, type, bytes and pttl. Up to 128 candidates. Continue until cursor 0, even with empty rows |
| POST inspect | `{"key":"YQ==","limit":4096}` | Row fields, version, truncated, value and optional members or cause |
| POST command | `{"args":["GET","a"]}` | kind, result and elapsed in milliseconds. Console bulk values decode as UTF-8 and are limited to 64 KiB |

Send X-CSRF-Token from status on each authenticated POST. Use standard padded base64 for keys and string inspection. The inspect limit is 1 to 1048576 bytes. A preview of collections contains count and up to 128 pairs of base64 strings in insertion order. The first component is empty for lists, the second empty for sets. A sorted set pairs each member with its score. The limiter shows metadata only. Missing keys use type none and pttl -2. An optional cause has at, source and reason. Persistent keys return -1. The console permits PING, ECHO, GET, TYPE, TTL, PTTL, EXISTS, STRLEN, DBSIZE and TIME.

Samples include ops per second, samples, p50, p95 and p99 in microseconds or null. Command durations include owner execution and forced commits, excluding transport and response encoding. Samples cover the most recent 65,536 socket commands in an interval. Keys, clients, estimatedBytes, payload bytes, heap, budget and queued bytes report current state. Expired, evicted, hits, misses, rx, tx and gcMs are cumulative. CPU is the JVM process load percentage when available. The slow array holds up to 24 redacted timings over 5 ms when diagnostics are on. No write API is available.

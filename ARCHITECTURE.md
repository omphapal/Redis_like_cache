# How OmCache executes a command

```mermaid
flowchart TD
  CLI[CLI or SDK] --> TCP[NIO selector]
  TCP --> D[Incremental RESP2 decoder]
  D --> T[Session and transaction checks]
  T --> E[Engine owner]
  Studio[Browser] --> H[Session and API checks]
  H --> Q[Bounded read queue]
  Q --> E
  E --> I[Heap index and deadlines]
  I --> J[Optional journal]
  J --> R[Ordered responses]
  I --> M[One second samples]
  M --> Studio
```

The protocol module encodes and progressively decodes length-delimited binary payloads. No delimiter search crosses into the body of a bulk string. One server selector owns the engine, transaction queues and subscription state. Accepted clients use TCP_NODELAY. A pass handles up to 64 frames per peer. A backlog of 256 KiB suspends reads. Large frames are bounded before allocation. The owner serializes all database commands, including the Studio queue, watch checks and the complete EXEC sequence.

The core uses an incrementally resized, separately chained hash index. An insertion-order tree allows a SCAN cursor to seek without visiting every earlier key. A second ordered tree stores only active deadlines. Replacing an item removes the old deadline before installing the new one. Lazy checks run during access, and the owner sweeps due entries on a 50 ms schedule. Millisecond deadlines use wall-clock time so downtime counts against TTL. A backwards clock adjustment can delay expiration.

Collections use validated copy-on-write updates. The engine preflights memory and possible eviction before committing new items. Memory weights approximate retained object costs. The embedded API serializes direct engine access under its own monitor. A separate worker set coalesces cache loads. See [command complexity and limits](COMMANDS.md).

For the network server, modification callbacks mark watches dirty and collect journal keys. Enabled persistence writes the final images of changed keys in a checksummed frame before the response is queued. Expensive operations such as forced writes, saves and large collections can delay unrelated clients. See [recovery](RECOVERY.md).

The optional same-origin HTTP server runs bounded workers. It submits read tasks to a queue of 64, and reads immutable-by-convention published samples without inspecting live engine structures across threads. Large previews are truncated by the owner. React renders at most 128 key rows per page. Vite splits Overview and Insights into lazy chunks. uPlot draws the charts. The bundled fonts and frontend licenses are included in Studio.

The Maven reactor contains protocol, core, client, CLI, embedded and server modules. The optional Spring starter uses Maven-installed core and client artifacts outside the main reactor. Benchmark and reference-client dependencies stay on test-only classpaths.

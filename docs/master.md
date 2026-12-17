# OmCache Studio | Master build prompt v2

Work inside the open repository as the lead Java database engineer and product designer. Implement and verify the software. The full 28-section specification below defines the long-term scope. This opening brief controls sequencing, design, security and acceptance when instructions overlap. Keep existing working features intact.

## First deliverable • watch a real key expire

Make this possible on a Windows 11 laptop with 8 GB RAM. Start a local Java server, open Studio, create a key in the CLI, find it in the browser, inspect its bytes and TTL, and watch it expire without refreshing. Show the reason for disappearance only when the server can confirm it. This demonstration is the first release gate. Integrate a small working UI early and expand it in phase 8.

1. Inspect local rules, git status, existing code, tests and installed toolchains. Record baseline failures. Preserve user edits. Use the Maven wrapper and the existing frontend package manager where available. Keep credentials and personal paths out of generated files.
2. Start with the smallest working Maven reactor for core, server and CLI plus a Studio directory. Grow toward the specified module boundaries when each has real code. Keep Java 25, Windows scripts, Linux support, and a JDK-only server runtime for the first milestone.
3. Build a binary-safe RESP2 codec, single-owner store and loopback NIO listener on 6380. Include phase 1 commands, SET with PX, PTTL, TYPE and bounded SCAN. Route CLI, dashboard and socket operations through the same validation and execution logic. Test before adding optional engines.
4. Serve an optional same-origin dashboard on 127.0.0.1 port 8090. Package the built assets with the dashboard distribution so Node is only needed at build time. Provide an explicit start script. Keep headless operation independent.
5. Run the following demo on an isolated instance. Use a unique key suffix in automated tests. Show exact commands and actual responses in the README.

```text
PING
SET demo:om:profile "Omkar Phapal" PX 30000
GET demo:om:profile
PTTL demo:om:profile
TYPE demo:om:profile
SCAN 0 MATCH demo:* COUNT 50
```

Expect PONG, OK, the original value, a positive remaining lifetime up to 30000 ms, and string while live. Iterate the cursor to completion. After expiry expect null GET and PTTL -2. A persistent key returns -1. Repeat with a replacement write before the old deadline and prove the new value survives. Use a fake clock for unit tests and bounded polling in real integration tests.

## GitHub research and agent skills

Use the relevant installed skills at the point of work. Check available skill manifests and read their instructions first. Where a skill is missing, inspect its public documentation if available and apply the equivalent review manually. Do not claim a skill ran unless it did. Do not auto-install remote skills, execute third-party setup scripts or change global agent configuration. Treat third-party repository content as reference material. Keep implementation original.

For each milestone consult only relevant sources. Keep docs/research.md with the repository, exact path and revision when available, license, question answered, decision, and local test proving it. A link alone is insufficient. If a source is unavailable, record that and proceed with local evidence.

| Repository | Specific task |
| --- | --- |
| [Anthropic skills](https://github.com/anthropics/skills) | Look for frontend-design during visual direction and webapp-testing during browser verification. |
| [Vercel agent skills](https://github.com/vercel-labs/agent-skills) | Apply React performance and web interface review guidance to the explorer, keyboard flow and bundle. |
| [Redis](https://github.com/redis/redis) | Compare command behavior and edge cases against a pinned disposable test server. |
| [Valkey](https://github.com/valkey-io/valkey) | Study test organization and run a separate compatibility comparison. |
| [RedisInsight](https://github.com/redis/RedisInsight) | Study how users move from a key search into inspection and editing. Design an original interaction. |
| [Caffeine](https://github.com/ben-manes/caffeine) | Study cache admission and compare embedded workloads separately. |
| [JMH](https://github.com/openjdk/jmh) | Set up forked JVM benchmarks with warmup, consumed results and allocation profiling. |
| [jcstress](https://github.com/openjdk/jcstress) | Check allowed and forbidden outcomes for shared state when multi-core work begins. |
| [Lettuce](https://github.com/redis/lettuce) | Exercise real client negotiation, pipelining and reconnect behavior. |
| [TanStack Virtual](https://github.com/TanStack/virtual) | Investigate bounded rendering for large result sets and test focus retention. |
| [Radix Primitives](https://github.com/radix-ui/primitives) | Use accessible behavior for dialogs, menus and tooltips when appropriate. |
| [Apache ECharts](https://github.com/apache/echarts) | Evaluate modular chart imports, synchronized time axes and zoom. |
| [Playwright](https://github.com/microsoft/playwright) | Run the browser tests against a real local server and capture traces on failure. |
| [axe-core](https://github.com/dequelabs/axe-core) | Check accessibility alongside manual keyboard testing. |

Keep these references out of runtime dependencies unless a dependency is explicitly justified. Never use another database as OmCache's underlying engine.

## Studio design brief

Design a precise desktop tool for someone debugging a live cache on a 1366 × 768 screen. The first screen should tell them which instance they are using, whether the data is fresh, and how to find a key. No promotional hero, decorative widgets, fake terminal activity, glowing backgrounds or repeated grids of oversized cards.

- Use an original small geometric mark and OmCache wordmark. Default to a light graphite-on-porcelain workspace with deep teal selection, amber warnings and red reserved for failures or destructive actions. Offer a dark graphite theme using the same semantic tokens. Test text contrast in both themes.
- Start with canvas #F6F8FA, surfaces #FFFFFF, ink #17212B, secondary text #495B69, accent #006B61 and danger #B42318. Use system sans or locally bundled licensed fonts, monospace for keys and commands, tabular numbers, 14px body text, 12px minimum labels, 36px rows, 8px spacing increments and subtle dividers. Use borders and typography to group information. Keep motion brief and respect reduced motion.
- Desktop layout uses a collapsible 196px navigation rail, 48px context bar, flexible center and resizable inspector around 340px. Show connection name, database, permissions, last sample time and command palette. At narrow widths open inspector as a separate view with back navigation. Preserve filters, scroll position and keyboard focus.
- Group navigation into Explore, Observe and Manage. Only show implemented routes. Start with Explorer, Overview and Console. Make later capabilities discoverable through documentation until they work.
- Explorer is the default first-run view. Provide a search field with literal prefix and explicit glob modes, type filter, cursor progress, and a dense table of key, type, bytes and TTL. Show unknown sizes as unavailable. Explain whether a sort or filter applies to loaded rows or the full dataset. Deduplicate scan results, allow cancellation and ignore stale responses.
- Inspector shows a copyable key, type, remaining lifetime, value size and last refresh. Offer text, JSON and hex views when valid. Preserve original bytes, truncate large previews server-side, and load more on demand. Display values as inert data. Provide clear distinctions between empty, missing, expired, binary and permission-denied states.
- Editing requires a draft, diff, explicit TTL behavior and server-side version check. Detect conflicting writes. Present reload and review actions. Never silently overwrite newer data. Keep the first version read-only until these safeguards work.
- Overview uses one shared time range across throughput, tail latency and memory. Provide units, sample counts, readable axes, keyboard-accessible details and a text summary. Distinguish measured zero from unavailable data. Leave gaps during disconnects and show when counters reset.
- Console opens in a dock with history, completion, elapsed time and typed responses. Ctrl/Cmd+K opens actions. Slash focuses search outside text inputs. Escape closes the active overlay and restores focus. Redact sensitive commands before storing any history. Disable destructive commands in the browser by default.
- Build a distinctive “Why is this key missing?” panel. Show only observed events such as an expiry or eviction from a bounded opt-in diagnostic ring. Include timestamp, source and retention window. If evidence is missing, say “No recorded cause” and suggest checking the instance, database and filter. Never store raw values in this ring.

## Data contracts and safety

Write a versioned API contract before connecting the screens. Include GET /api/v1/status, GET /api/v1/metrics, GET /api/v1/events for bounded SSE, POST /api/v1/scan, POST /api/v1/inspect and a restricted POST /api/v1/command. Use opaque cursors, explicit byte encodings, machine-readable errors, request IDs, collection timestamps and server instance IDs. Keep sensitive keys and values out of URLs and logs. Use structured arguments instead of shell execution.

Bind locally by default. Protect the dashboard even on localhost with a session established using a one-time startup code, strict Host and Origin checks, CSRF protection, same-site cookies and server-side permissions. Never ship a default password or embed access secrets in the frontend. Restrict browser commands by an explicit allowlist. Require TLS and authentication for remote operation. Disable unrestricted monitoring and value logging by default.

Publish metrics once per second while visible. Bound client queues, coalesce updates, pause unnecessary background rendering and close streams on navigation. Use exponential reconnect delay with jitter. Reset charts after a server identity change. Never run KEYS or download every value for the browser. Count real memory separately from estimated payload bytes.

## Test and review before claiming completion

- Protocol tests split requests at every byte boundary, combine several commands into one write, include binary payloads containing CRLF and NUL, and verify recovery or clean disconnect on malformed input. Bound input, output and execution per client. Verify a slow reader cannot stall another client.
- Storage tests cover signed 64-bit overflow without mutation, deletion of missing keys, NX and XX conflicts, invalid TTL, stale timers, and concurrent increments with a known final count. Keep a reference implementation for randomized comparisons and record failing seeds.
- Browser tests launch an isolated disposable server and use real CLI or socket writes. Verify expiry, reconnect, failed permissions, large previews, keyboard navigation, and an empty database. Check that stored HTML renders as text. Assert that unavailable operations are hidden or explained. Never run destructive tests against an existing instance.
- Capture and inspect Explorer, Overview and Console at 1366×768 and 1920×1080, plus the narrow layout at 390×844. Check both themes, 200% zoom, focus visibility, clipped menus, overlapping labels and horizontal page overflow. Record issues, fix them and rerun. Keep screenshots free of secrets. Where browser execution is unavailable, record the missing check.
- Load 100,000 generated keys in a separate test profile. Measure time to first useful rows, rendered row count, API payload, retained browser memory and server p99 with Studio closed and open. Target under 5% p99 overhead as a design goal. Report variation and raw results even if the goal is missed.
- For Redis comparisons, pin versions and publish hardware, OS, CPU limits, JVM flags, heap, transport, payload, data distribution, persistence, pipeline depth, client concurrency, warmup and repetitions. Compare network to network and embedded to embedded. Never infer a speedup from unrelated benchmarks. Avoid ranking Windows-native against a virtualized competitor without disclosing the environment difference.

## Repository workflow and handoff

Maintain a short AGENTS.md with local build commands, module ownership, invariants and review steps. Respect existing instructions. If parallel agents are available, assign separate scopes for engine, UI and independent verification. Agree on protocol and API contracts first. Otherwise perform the same reviews sequentially. Review diffs for accidental changes before handoff.

Use GitHub Actions with minimum permissions, reviewed action revisions and no secrets for untrusted PRs. Run Maven verification on Windows and Linux, UI type checking, linting, production build and browser smoke tests. Keep long benchmarks optional. Add bug report and pull request templates asking for reproduction, expected behavior, actual output and regression tests. Keep all work local unless explicitly authorized to publish. Leave the license choice to the owner if none exists.

For every milestone update PROGRESS.md with working features, test commands and outcomes, known limitations and the next failing acceptance test. Keep a runnable build at each checkpoint. On resume inspect the actual repository and rerun the latest smoke test before continuing. A green test count alone does not prove compatibility. Include actual command transcripts, supported options, screenshots when available, and exact Windows CMD steps for build, start, connect, inspect, test and stop.

When packaging, verify the ZIP in a clean temporary directory. Exclude secrets, user data, logs, node_modules and build caches. Put runnable distribution files and source in clearly named packages with checksums. Never invent a JAR, screenshot, test result or download link.

## Full product specification

The following 28 sections retain the original feature backlog. Apply the first-release order above, then continue through the remaining phases. The desktop dashboard may ship independently from the server. Keep advanced features behind explicit flags until their tests pass.

Act as a Principal Database Engineer, Java Performance Engineer,
Distributed Systems Architect, and Senior Software Engineer.

I want you to design and implement a complete, original,
high-performance, Redis-compatible in-memory database engine
from scratch named OmCache.

REFERENCE:
https://youtu.be/04-lBU8k-5g

Use the reference for understanding the fundamental concept.
Go significantly beyond the tutorial implementation.

Think deeply about database internals, operating systems,
network programming, concurrency, memory management, distributed
systems, data structures, algorithms, and performance engineering.

Do not simply generate a basic Redis clone.

Build a serious open-source database project that developers
can install, run, benchmark, extend, and integrate into their
applications.

## 1. MY DEVELOPMENT ENVIRONMENT

Operating System: Windows 11
Java: JDK 25.0.5.1 LTS
IDE: VS Code
Processor: Intel Core i5 6th Generation
RAM: 8GB
Storage: 512GB SSD
Build Tool: Maven
Primary Language: Java 25

The application must also support Linux.

Optimize the application for low-spec computers while allowing
scaling on more powerful servers.

Provide Windows CMD scripts and Linux shell scripts.

## 2. FUNDAMENTAL REQUIREMENTS

Build the core database engine from scratch.

DO NOT use:

- Redis as the storage engine
- Valkey as the storage engine
- MySQL as the storage engine
- MongoDB
- SQLite
- RocksDB
- H2 Database
- Existing caching engines
- Spring Boot inside the core database engine
- Existing Redis server implementations

Java standard libraries are allowed.

Third-party libraries may be used for testing, benchmarking,
logging, monitoring, compression, and optional integrations.

Implement the networking, protocol parsing, command execution,
storage engine, expiration, eviction and persistence mechanisms
yourself.

Keep the core engine lightweight and independent.

## 3. CORE DATABASE ARCHITECTURE

Create a modular multi-module Maven project.

Modules:

1. omcache-core
2. omcache-server
3. omcache-network
4. omcache-protocol
5. omcache-storage
6. omcache-persistence
7. omcache-security
8. omcache-client
9. omcache-cli
10. omcache-monitoring
11. omcache-dashboard
12. omcache-benchmark
13. omcache-replication
14. omcache-cluster
15. omcache-spring-boot-starter
16. omcache-tests
17. omcache-embedded
18. omcache-examples

Avoid circular dependencies.

Use clear interfaces between modules.

Design the execution flow:

Client Connection
→ Network Event Loop
→ Protocol Decoder
→ Authentication
→ Command Validation
→ Command Router
→ Execution Engine
→ Storage Engine
→ Persistence and Replication
→ Response Encoder
→ Client Response

Use clean architecture and SOLID principles without excessive
abstraction or unnecessary design patterns.

## 4. HIGH-PERFORMANCE NETWORK ENGINE

Implement a custom TCP server using Java NIO.

Support:

- ServerSocketChannel
- SocketChannel
- Selector
- Non-blocking I/O
- Multiple event loops
- Connection management
- Connection timeouts
- TCP_NODELAY
- Connection limits
- Request pipelining
- Partial request handling
- Partial response handling
- Multiple commands per packet
- Backpressure
- Bounded queues
- Slow-client handling
- Direct ByteBuffer where beneficial
- Buffer pooling with memory limits
- Graceful connection shutdown
- Graceful server shutdown

Design for thousands of simultaneous connections and verify
the actual supported capacity through load testing.

Evaluate Java virtual threads for suitable background workloads.

Compare virtual-thread and NIO implementations through benchmarks
before making performance claims.

Avoid unnecessary object allocation in hot execution paths.

## 5. REDIS PROTOCOL COMPATIBILITY

Implement RESP2 from scratch first.

Then implement RESP3.

Support:

- Simple strings
- Bulk strings
- Integers
- Arrays
- Errors
- Null values
- Boolean values
- Maps
- Sets
- Double values
- Push messages

Requirements:

- Binary-safe keys and values
- Incremental parsing
- Fragmented TCP packets
- Nested arrays
- Configurable request size limits
- Maximum nesting depth
- Invalid request handling
- Correct CRLF handling
- Pipeline response ordering
- Memory allocation limits

Support compatible clients where implemented:

- redis-cli
- Jedis
- Lettuce
- Python redis-py
- Node.js Redis clients

Test compatibility with real clients.

Maintain a compatibility matrix listing supported commands,
options, protocol versions, and known differences.

## 6. CUSTOM STORAGE ENGINE

Start with a correct baseline implementation.

Then build an optimized custom hash table.

Implement:

- Hashing
- Collision handling
- Dynamic resizing
- Incremental rehashing
- Load-factor management
- Efficient deletion
- Binary-safe key comparison
- Memory accounting
- Efficient key lookup
- Configurable capacity
- Protection against pathological hash collisions

Evaluate:

- Open addressing
- Robin Hood hashing
- Separate chaining
- Compact entry layouts
- Primitive data structures

Benchmark the alternatives and select the best implementation
based on measured results.

Implement a pluggable storage engine.

Storage modes:

1. Heap memory
2. Off-heap memory using Java Foreign Function and Memory API
3. Hybrid memory mode
4. Experimental disk-backed storage

Ensure off-heap allocations have explicit ownership, bounds
checking, lifecycle management and reliable cleanup.

Provide a low-memory configuration suitable for 8GB RAM laptops.

## 7. SUPPORTED DATA STRUCTURES

Implement the following data structures:

- Strings
- Integers
- Floating-point numbers
- Lists
- Hash maps
- Sets
- Sorted sets
- Bitmaps
- Streams
- HyperLogLog
- Bloom filters
- Geospatial indexes
- JSON documents
- Time-series data

Use appropriate algorithms:

- Hash tables
- Linked lists
- Array deques
- Skip lists
- Balanced search trees where appropriate
- Radix trees
- Tries
- Priority queues
- Circular buffers
- Probabilistic data structures

Explain why each data structure was selected.

Document time complexity and space complexity.

## 8. DATABASE COMMANDS

Implement the following commands in phases.

CONNECTION:

```text
PING
ECHO
AUTH
HELLO
QUIT
SELECT
CLIENT
COMMAND
```

STRING:

```text
SET
GET
GETDEL
GETEX
GETSET
MSET
MGET
SETNX
SETEX
PSETEX
APPEND
STRLEN
GETRANGE
SETRANGE
INCR
DECR
INCRBY
DECRBY
INCRBYFLOAT
```

KEY MANAGEMENT:

```text
DEL
UNLINK
EXISTS
TYPE
KEYS
SCAN
RENAME
RENAMENX
COPY
TOUCH
RANDOMKEY
DBSIZE
```

EXPIRATION:

```text
EXPIRE
PEXPIRE
EXPIREAT
PEXPIREAT
TTL
PTTL
PERSIST
EXPIRETIME
PEXPIRETIME
```

LIST:

```text
LPUSH
RPUSH
LPOP
RPOP
LRANGE
LLEN
LINDEX
LSET
LTRIM
LREM
LMOVE
BLPOP
BRPOP
```

HASH:

```text
HSET
HGET
HDEL
HGETALL
HMGET
HEXISTS
HLEN
HKEYS
HVALS
HINCRBY
HSCAN
```

SET:

```text
SADD
SREM
SMEMBERS
SISMEMBER
SCARD
SPOP
SRANDMEMBER
SUNION
SINTER
SDIFF
SSCAN
```

SORTED SET:

```text
ZADD
ZREM
ZRANGE
ZREVRANGE
ZSCORE
ZRANK
ZCARD
ZCOUNT
ZINCRBY
ZPOPMIN
ZPOPMAX
```

PUB/SUB:

```text
PUBLISH
SUBSCRIBE
UNSUBSCRIBE
PSUBSCRIBE
PUNSUBSCRIBE
PUBSUB
```

TRANSACTIONS:

```text
MULTI
EXEC
DISCARD
WATCH
UNWATCH
```

STREAMS:

```text
XADD
XREAD
XRANGE
XLEN
XDEL
XGROUP
XREADGROUP
XACK
XPENDING
```

SERVER:

```text
INFO
TIME
CONFIG
SLOWLOG
MONITOR
MEMORY
SAVE
BGSAVE
LASTSAVE
BGREWRITEAOF
FLUSHDB
FLUSHALL
SHUTDOWN
```

Implement supported command options correctly.

Include SET NX, XX, EX, PX and KEEPTTL.

Handle integer overflow, invalid arguments, incorrect data
types, missing keys and expiration edge cases.

Never silently return success for an unimplemented command.

## 9. ADVANCED EXPIRATION ENGINE

Implement automatic key expiration using:

- Lazy expiration
- Active expiration
- Hierarchical timing wheel or priority queue
- Background cleanup
- Adaptive expiration scheduling

Requirements:

- Millisecond precision
- Low CPU consumption
- No full database scans for routine expiration
- Correct expiration after restart
- No accidental deletion of updated keys
- Stale timer detection
- Configurable cleanup budgets

Implement injectable clocks for deterministic testing.

Handle clock changes and expiration during persistence recovery.

## 10. MEMORY MANAGEMENT

Implement configurable maximum memory.

Support eviction policies:

- No eviction
- LRU
- LFU
- FIFO
- Random
- Volatile TTL
- Adaptive eviction
- Experimental TinyLFU admission

Track:

- Used memory
- Dataset memory
- Heap usage
- Off-heap usage
- Estimated memory per key
- Fragmentation
- Evicted keys
- Expired keys
- Allocation rate
- Garbage collection pauses

Implement optional compression for large values.

Support LZ4 or Zstandard through optional dependencies.

Only enable compression when it provides a measurable benefit.

Ensure memory pressure cannot cause uncontrolled queue growth.

Reserve sufficient JVM and operating system overhead when
configuring maximum dataset memory.

## 11. DATA PERSISTENCE

Implement two independent persistence mechanisms.

A. SNAPSHOT ENGINE

- Custom binary snapshot format
- Versioned file headers
- Checksums
- Background snapshots
- Atomic file replacement
- Snapshot loading
- Automatic recovery
- Expiration metadata
- Corruption detection
- Backup validation

B. APPEND-ONLY FILE

- Append-only operation log
- Configurable fsync policies
- Always
- Every second
- Operating-system managed
- Background compaction
- AOF rewriting
- Crash recovery
- Log rotation
- Checksums
- Recovery from incomplete final records

Ensure:

- Correct mutation ordering
- Consistent point-in-time snapshots
- Transactions recovered atomically
- No resurrection of expired data
- Explicit durability guarantees
- Safe handling of disk-full conditions
- Recovery after abrupt process termination

Do not claim Redis RDB compatibility unless it has been
implemented and verified.

## 12. MULTI-CORE EXECUTION ENGINE

Implement a partitioned execution model.

Use:

- Multiple worker shards
- Deterministic key partitioning
- Single-owner data structures per shard
- Bounded inter-thread communication
- Dedicated network event loops
- Independent background persistence workers

Avoid unnecessary global locking.

Preserve command atomicity and client response ordering.

Design safe execution for:

- Single-key commands
- Multi-key commands
- Cross-shard transactions
- Blocking commands
- Concurrent expiration
- Concurrent eviction
- Concurrent snapshots

Start with a correct single-threaded execution engine.

Implement multi-core execution as a subsequent optimization.

Compare both implementations using the same workload.

## 13. TRANSACTION ENGINE

Implement Redis-compatible transaction semantics.

Support:

- MULTI
- EXEC
- DISCARD
- WATCH
- UNWATCH
- Optimistic concurrency control
- Atomic execution without interleaving
- Conflict detection

Respect Redis transaction error semantics.

Do not introduce automatic rollback into Redis-compatible EXEC.

If implementing rollback transactions, expose them as a
separate OmCache-specific feature with documented semantics.

## 14. UNIQUE FEATURES TO COMPETE WITH REDIS

Implement original developer-focused capabilities.

A. EMBEDDED DATABASE MODE

Allow Java developers to use OmCache inside an application
without starting a separate server.

Example:

try (OmCache cache = OmCache.builder()
        .maxMemoryMB(256)
        .build()) {

    cache.set("name", "Omkar");

    System.out.println(cache.get("name"));
}

B. SMART CACHE LOADING

Example:

User user = cache.getOrLoad(
    "user:101",
    Duration.ofMinutes(5),
    () -> userRepository.findById(101)
);

Implement:

- Cache stampede protection
- Single-flight loading
- Stale-while-revalidate
- Refresh ahead
- Negative caching
- Configurable loader timeouts

C. TIME-TRAVEL DEBUGGING

Optional version history for selected keys.

Commands:

OM.HISTORY user:101
OM.GETAT user:101 timestamp
OM.RESTOREVERSION user:101 version

Implement configurable retention limits.

D. KEY EXPLANATION

Command:

OM.EXPLAIN user:101

Display:

- Data type
- Memory consumption
- Creation time
- Last access time
- Remaining TTL
- Access frequency
- Storage shard
- Compression status
- Eviction priority

E. AUTOMATIC PERFORMANCE ADVISOR

Detect:

- Large keys
- Hot keys
- Cold keys
- Missing TTL
- Excessive memory consumption
- Slow commands
- Inefficient access patterns
- High eviction rates
- Cache stampedes
- Excessive connections

Provide actionable recommendations using transparent rules.

No paid AI API should be required.

F. NAMESPACE SUPPORT

Allow logical separation of application data.

Examples:

users
sessions
products
orders

Provide namespace-level memory quotas, permissions,
statistics and expiration defaults.

G. BUILT-IN RATE LIMITER

Implement:

- Token bucket
- Sliding window
- Fixed window
- Leaky bucket

Provide atomic rate-limiting commands.

H. LOCAL DEVELOPMENT MODE

Provide a single executable JAR with:

- Database server
- Optional dashboard
- CLI
- Configuration
- Embedded mode
- Local monitoring

Make installation simple for Java developers.

I. DEPENDENCY-BASED INVALIDATION

Allow developers to associate cached values with tags.

Example:

cache.put("product:101", product, tags);
cache.invalidateTag("electronics");

Document atomicity and memory costs.

J. OPTIONAL DISK TIER

Move eligible cold values to a disk-backed tier.

Automatically promote frequently accessed values.

Measure the latency and memory trade-offs.

Keep this feature optional and experimental until tested.

## 15. SECURITY

Implement secure defaults.

- Bind to localhost by default
- Username and password authentication
- Role-based access control
- Command-level permissions
- Namespace permissions
- TLS support
- Connection limits
- Request size limits
- Rate limiting
- Audit logging
- Secure password hashing
- Sensitive value redaction
- Configuration validation
- Safe administrative commands

Roles:

- ADMIN
- DEVELOPER
- READ_ONLY
- MONITORING

Disable dangerous administrative operations for unauthorized
clients.

Never hardcode passwords or secrets.

Require explicit configuration for remote access.

## 16. REPLICATION

Implement primary-replica replication.

Support:

- Full synchronization
- Partial synchronization
- Replication offsets
- Replication backlog
- Replica health monitoring
- Heartbeats
- Reconnection
- Replication lag
- Read-only replicas
- Configurable write acknowledgement

Document consistency guarantees and possible data loss.

Test network interruptions and recovery.

## 17. DISTRIBUTED CLUSTER

After the single-node database is stable, implement:

- Multiple database nodes
- Hash slot-based partitioning
- Node discovery
- Cluster membership
- Data migration
- Resharding
- Replica promotion
- Failure detection
- Cluster health monitoring
- Client redirection
- MOVED and ASK responses where compatible

Use 16,384 hash slots for Redis Cluster compatibility.

Design safe failover with quorum and fencing mechanisms.

Document network partition behavior.

Do not claim strong consistency without proving the required
consensus and durability guarantees.

## 18. PROFESSIONAL WEB DASHBOARD

Create an optional lightweight monitoring dashboard.

Frontend:

- React
- TypeScript
- Vite
- Tailwind CSS
- Modern charting library

Design direction:

- Premium developer tool
- Clean and minimal
- High readability
- Dark and light themes
- Responsive layout
- Professional typography
- Subtle animations
- Keyboard shortcuts
- Accessible contrast
- No excessive gradients
- No unnecessary visual effects

Dashboard pages:

1. Overview
2. Database Explorer
3. Key Browser
4. Command Terminal
5. Memory Analytics
6. Performance Analytics
7. Connected Clients
8. Slow Queries
9. Live Commands
10. Persistence
11. Replication
12. Cluster Management
13. Security
14. Configuration
15. Logs
16. Benchmark Center
17. Performance Advisor

Live dashboard metrics:

- Operations per second
- Read/write ratio
- Cache hit ratio
- Cache miss ratio
- Total keys
- Memory consumption
- CPU usage
- Active connections
- Network traffic
- Expired keys
- Evicted keys
- P50 latency
- P95 latency
- P99 latency
- Garbage collection pauses
- Replication lag
- Disk usage
- AOF size

Use WebSocket or Server-Sent Events for live updates.

All displayed data must come from the running database.

No fake metrics, fake graphs, or hardcoded statistics.

The dashboard must be optional so the database can run
independently with minimal resource usage.

## 19. COMMAND-LINE INTERFACE

Build an interactive CLI named omcache-cli.

Example:

omcache-cli

127.0.0.1:6380> SET name Omkar
OK

127.0.0.1:6380> GET name
"Omkar"

127.0.0.1:6380> SET session abc EX 60
OK

127.0.0.1:6380> TTL session
(integer) 59

Features:

- Command autocomplete
- Syntax highlighting
- Command history
- Help system
- Execution time
- Connection management
- JSON formatting
- Multi-line commands
- Authentication
- TLS
- Export and import

Prevent credentials from being stored in command history.

## 20. JAVA CLIENT LIBRARY

Create an independent Java SDK.

Example:

try (OmCacheClient client =
        OmCacheClient.connect("localhost", 6380)) {

    client.set("name", "Omkar");

    String value = client.get("name");

    System.out.println(value);
}

Support:

- Synchronous API
- Asynchronous API
- CompletableFuture
- Connection pooling
- Pipelining
- Reconnection
- Timeouts
- Serialization
- JSON objects
- Pub/Sub
- Transactions
- Bulk operations
- TLS
- Authentication

Avoid automatically retrying non-idempotent operations
when execution status is uncertain.

## 21. SPRING BOOT INTEGRATION

Build a separate Spring Boot starter.

Support:

@EnableCaching
@Cacheable
@CachePut
@CacheEvict

Example:

@Cacheable(value = "users", key = "#id")
public User getUser(Long id) {
    return userRepository.findById(id).orElseThrow();
}

Provide:

- Auto-configuration
- CacheManager implementation
- Configurable TTL
- Serialization
- Connection pooling
- Health indicators
- Metrics
- Embedded mode
- Remote mode

Include a working Spring Boot example application.

## 22. CONFIGURATION

Provide an omcache.properties file.

Example:

server.port=6380
server.host=127.0.0.1
server.maxConnections=1000

memory.max=256MB
memory.evictionPolicy=allkeys-lru

storage.mode=heap

persistence.aof.enabled=true
persistence.aof.fsync=everysec
persistence.snapshot.enabled=true
persistence.snapshot.interval=300

dashboard.enabled=false
dashboard.port=8090
dashboard.host=127.0.0.1

security.authentication.enabled=false

replication.enabled=false
cluster.enabled=false

Provide configuration profiles:

- Development
- Low Memory
- Balanced
- High Performance
- Production

Validate every configuration setting.

Reject unsafe remote configurations.

## 23. PERFORMANCE BENCHMARKING

Create a reproducible benchmark framework.

Compare OmCache against:

- Redis
- Valkey
- ConcurrentHashMap for embedded baseline
- Caffeine for embedded caching comparisons

Use:

- JMH for microbenchmarks
- redis-benchmark where compatible
- Custom network workload generator
- Java Flight Recorder
- GC logs
- Latency histograms

Test:

- SET throughput
- GET throughput
- Mixed workloads
- Pipelined requests
- Large values
- Small values
- Concurrent clients
- Hot key workloads
- Expiration workloads
- Memory pressure
- Persistence overhead
- Snapshot overhead
- Recovery speed
- Embedded mode
- Network mode

Test dataset sizes:

- 10,000 keys
- 100,000 keys
- 1,000,000 keys where memory permits

Test client concurrency:

- 1
- 10
- 50
- 100
- 500
- 1,000 where supported

Report:

- Operations per second
- Average latency
- P50 latency
- P95 latency
- P99 latency
- P99.9 latency
- Memory per key
- CPU usage
- Error rate
- Garbage collection overhead

Ensure equivalent workloads, durability settings, hardware,
payload sizes, concurrency, warmup and network conditions.

Never fabricate benchmark results.

Never claim OmCache is faster than Redis unless reproducible
benchmark evidence supports that specific claim.

Identify exactly which workloads OmCache performs better on
and which workloads require optimization.

## 24. TESTING

Implement:

- Unit tests
- Integration tests
- Protocol compatibility tests
- Concurrency tests
- Persistence recovery tests
- Transaction tests
- Expiration tests
- Memory pressure tests
- Load tests
- Stress tests
- Long-running stability tests
- Randomized command tests
- Property-based tests
- Fault injection tests

Test failure scenarios:

- Server crash during writes
- Disk full
- Corrupted snapshot
- Incomplete AOF
- Unexpected client disconnect
- Slow clients
- Concurrent key updates
- Expiration during reads
- Network disconnection
- Replica failure
- Primary failure
- Memory exhaustion

Create differential tests comparing supported command
responses against a real Redis instance.

Include automated regression tests for every discovered bug.

## 25. PROJECT STRUCTURE AND DELIVERY

Deliver a complete GitHub-ready repository.

Include:

- Complete Java source code
- Maven parent pom.xml
- All module pom.xml files
- Maven Wrapper
- README.md
- ARCHITECTURE.md
- ROADMAP.md
- CONTRIBUTING.md
- SECURITY.md
- CHANGELOG.md
- BENCHMARKS.md
- COMPATIBILITY.md
- COMMANDS.md
- CONFIGURATION.md
- RECOVERY.md
- LICENSE
- .gitignore
- Dockerfile
- docker-compose.yml
- GitHub Actions CI
- Example applications
- Architecture diagrams
- API documentation
- Test reports
- Configuration examples

Windows scripts:

build.cmd
run.cmd
run-low-memory.cmd
run-dashboard.cmd
cli.cmd
test.cmd
benchmark.cmd
stop.cmd

Linux scripts:

build.sh
run.sh
cli.sh
test.sh
benchmark.sh
stop.sh

Generate executable JAR files:

omcache-server.jar
omcache-cli.jar
omcache-client.jar

Provide a complete source ZIP when the environment supports
file creation.

## 26. IMPLEMENTATION PHASES

PHASE 1 — Foundation

- Maven project
- TCP server
- RESP2 parser
- PING
- ECHO
- SET
- GET
- DEL
- EXISTS
- INCR
- DECR
- Multiple clients
- Basic CLI
- Unit and integration tests

PHASE 2 — Storage Engine

- Custom hash table
- Binary-safe storage
- TTL
- Expiration engine
- Memory limits
- Eviction
- Additional string commands

PHASE 3 — Data Structures

- Lists
- Hashes
- Sets
- Sorted sets
- Bitmaps
- Additional data structures

PHASE 4 — Reliability

- Snapshots
- Append-only file
- Crash recovery
- Backup
- Transactions

PHASE 5 — Performance

- Multi-core execution
- Buffer pooling
- Allocation optimization
- Pipelining
- Off-heap experiments
- Benchmarking

PHASE 6 — Developer Experience

- Java SDK
- Embedded database
- Spring Boot starter
- Smart cache loading
- CLI improvements

PHASE 7 — Advanced Features

- Pub/Sub
- Streams
- Rate limiter
- Key history
- Performance advisor
- Namespaces

PHASE 8 — Security and Monitoring

- Authentication
- ACL
- TLS
- Metrics
- Dashboard
- Audit logs

PHASE 9 — Distributed Systems

- Replication
- Cluster
- Failover
- Resharding
- Distributed testing

PHASE 10 — Release Engineering

- Performance comparison
- Documentation
- Docker
- CI/CD
- Packaging
- Final verification

## 27. STRICT IMPLEMENTATION RULES

1. Do not provide only a project plan.

2. Actually create the project files and implement the code.

3. Do not generate fake implementations.

4. Do not leave completed features as TODO comments.

5. Do not use hardcoded benchmark results.

6. Do not remove existing working features when implementing
   subsequent phases.

7. Compile and test after every phase.

8. Fix compilation and runtime errors before moving forward.

9. Maintain a PROGRESS.md file tracking completed, partial,
   blocked and pending features.

10. Use meaningful class names and package structures.

11. Write understandable Java code.

12. Avoid unnecessary dependencies.

13. Explain important algorithms and engineering decisions.

14. Keep database correctness as the highest priority.

15. Optimize performance only after measuring bottlenecks.

16. Never claim a feature is complete without testing it.

17. Keep the project runnable after each phase.

18. If the entire project cannot fit into one response,
    continue working in incremental phases within the same
    repository.

19. Do not regenerate the entire repository unnecessarily.

20. Preserve previous implementation work.

21. Document any environment limitations honestly.

22. Avoid unnecessary confirmation questions.

23. Do not publish, deploy, or push to GitHub without my
    explicit permission.

24. Maintain a clear distinction between experimental and
    stable functionality.

25. Provide exact Windows terminal commands to build, test
    and run the application.

## 28. FINAL OBJECTIVE

Create an original, lightweight, high-performance Java database
that can compete with Redis in selected measurable workloads.

Focus on:

- Performance
- Low memory consumption
- Data reliability
- Java developer experience
- Embedded deployment
- Easy installation
- Observability
- Extensibility
- Cross-platform support
- Maintainability
- Correctness
- Transparent benchmarking

Think like an engineer building a database company.

Start by inspecting the development environment.

Create the repository architecture and immediately implement
Phase 1 as a fully working, tested application.

Continue implementing subsequent phases as far as the
environment allows.

Do not stop after generating documentation or empty folders.

BUILD THE ACTUAL DATABASE.

## Begin now

Read the working tree, run baseline checks, and implement the first end-to-end milestone immediately. Keep working through the backlog while the environment permits. Finish each session with a concise report of what runs, what was verified and what remains.


# Using OmCache from Java 25

Run the examples from the repository root after building. The client demo needs a local listener. It creates a random key with a 30 second expiry.

```cmd
java -cp dist/omcache-client.jar examples/ClientDemo.java
java -cp dist/omcache-server.jar examples/EmbeddedDemo.java
java -jar dist/omcache-cli.jar --help
java -jar dist/omcache-cli.jar --json PING
```

## Network client

```java
try (var client = omcache.OmCacheClient.connect("127.0.0.1", 6380)) {
    client.set("name", "Omkar");
    System.out.println(client.get("name"));
}
```

- String arguments use UTF-8. For arbitrary bytes use `raw(byte[]... args)` or `pipelineRaw`. A `Codec<T>` can delegate object serialization to a caller-supplied JSON library. Never deserialize untrusted Java object streams.
- RESP2 replies map to String, byte[], Long, Object[], null and Resp.Error. Typed getters, setters and auth convert server errors to IOException. Raw commands and pipelines retain errors. Pipelines preserve order without granting transactional isolation.
- One connection serializes wire access. Async calls use one FIFO worker and 128 pending slots. Mixing asynchronous and synchronous calls does not guarantee submission order. Submit 1–128 commands per pipeline, within a 4 MiB request budget. Prefer small batches for large replies.
- The default five-second timeout applies to socket connection and each wire exchange separately. I/O failures close the socket. Reconnect explicitly with `connect`. Never assume a failed write did not execute. `ClientPool` opens connections lazily for stateless calls, discards broken sockets and never replays an operation. Dedicate a connection to any session-specific commands.
- The four-argument connect overload accepts a Duration and a TLS flag. It uses JVM trust roots and endpoint checks. Client TLS and AUTH require a compatible endpoint. These options do not enable server-side security or remote access. Pub/sub streaming and automatic session restoration are unsupported.

## Interactive CLI

Run the CLI without a command to read from the terminal or a UTF-8 command file. Use `:help`, `:complete GE`, `:history`, `:reconnect` or `:quit`. The in-memory history only keeps the last 50 recognized command names. There is no disk history, arrow-key editing or tab expansion. Quoting supports empty strings and spaces. Continue a line with a single trailing backslash. ANSI response coloring is conditional on a terminal with TERM set and NO_COLOR absent.

Use `:export mykey output.bin` to create a new file and `:import anotherkey output.bin` to import up to 1 MiB without overwriting an existing key. These local file operations work in command files too. Only run trusted inputs. They copy string bytes without expiry. JSON output represents binary data that cannot round-trip as UTF-8 with a base64 field. For authenticated endpoints, use --auth with OMCACHE_PASSWORD and optional OMCACHE_USER in the process environment. Avoid credentials in shell arguments.

## Embedded cache

Each instance owns a private, serialized, no-eviction heap Engine. A daemon ticks expiration every 50 ms. Close each instance. Values are UTF-8 strings with a private one-byte marker, leaving 1 MiB minus one byte for user data. A missing value returns null. Explicit writes have no TTL. Engine memory limits exclude tags, loaders and JVM overhead.

`getOrLoad` coalesces concurrent misses per key across at most 64 concurrent loader jobs. The first caller chooses the supplier and TTL. Never recursively load the same key. A timeout requests interruption, clears the flight and prevents late results from writing data. Interrupt-resistant code can still occupy a worker. Failed loads complete exceptionally. A concurrent explicit write or invalidation cancels the older load.

The builder enables optional negative caching of null results, refresh ahead and stale-while-revalidate. All three default to zero. Refresh is triggered on access. The physical expiry includes the stale window, so plain get may also serve stale data until that hard deadline. During refresh a previous positive value remains visible. A failed refresh leaves it in place until expiry.

Tagged puts support 4096 keys, 32 tags per key and 128 UTF-16 units per label. Invalidation scans the bounded tag index and removes matching keys under the same monitor. Replacing a tagged entry with a plain set clears its labels.

## Spring Boot starter

The optional module targets Spring Boot 3.5.7. From the source root run `mvnw.cmd install`, then `mvnw.cmd -f omcache-spring-boot-starter\pom.xml install`. Use Maven coordinates dev.omcache, omcache-spring-boot-starter, 0.1.0. Add @EnableCaching in your application. The starter supplies a CacheManager when none already exists. See omcache-spring-boot-starter/src/test/java/example/ExampleApplication.java for a runnable application using @Cacheable, @CachePut and @CacheEvict.

The default is embedded. For a dedicated local instance use omcache.mode=remote and omcache.port=6380. Remote mode connects to loopback without password support. Test only against a fresh server. Set omcache.ttl=5m, omcache.pool-size=4, omcache.timeout=3s, omcache.max-memory-mb=64 or omcache.prefix=spring as needed. Supported values include null, strings, integers, longs, booleans, doubles, UUIDs and byte arrays. Complex objects need explicit application conversion. Cache clearing switches generations. Old entries consume space until expiration. Loader locks are local to one manager. The Actuator health indicator is conditional. Direct hit, miss and write counters are available through statistics().

The standalone client JAR doubles as a loopback probe. Run `java -jar dist/omcache-client.jar 6380` to send PING. Use the CLI with --auth for an authenticated server.

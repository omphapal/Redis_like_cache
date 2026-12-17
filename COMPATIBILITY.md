# Compatibility boundaries

| Interface | Observed result | Limits |
| --- | --- | --- |
| RESP2 | Fragmentation, binary CRLF and NUL, pipelines, nested replies, connection errors and null arrays tested | Requests must be arrays of non-null bulk strings. No inline commands or RESP3 |
| Redis 7.2.7 | 572 normalized comparisons matched | Selected string, key, numeric, expiration, binary and scan cases |
| Valkey 8.0.2 | 572 separate comparisons matched | Same scope. No snapshot or journal interoperability |
| redis-py 5.2.1 | Used in the comparison harness | Explicit RESP2 and normalized error behavior |
| redis-cli 7.2.7 | PING smoke passed | Use explicit port and RESP2 |
| Lettuce 6.5.5.RELEASE | Activation, ordered pipeline and reconnect passed | Force RESP2, no HELLO negotiation |
| Spring Boot 3.5.7 | Embedded and loopback tests passed | Scalar codec, no remote credentials or TLS |
| Node clients and Jedis | Not verified | Modern negotiation may need unsupported commands |

[Command forms](COMMANDS.md) are authoritative. DB 0 only. Unsupported operations return errors. UNLINK is synchronous. Collection options, decimal precision, sorted-set bounds and transaction queue limits differ from Redis. Pub/sub requires an explicitly named subscription per request. AOF and snapshots have original formats. KEYS, FLUSHALL, FLUSHDB, MONITOR, CONFIG, socket SHUTDOWN, blocking list commands, streams, clustering and replication are unavailable.

[Reproduction notes](docs/research.md) · [Comparison output](docs/differential.txt) · [Comparison source](tests/differential.py)

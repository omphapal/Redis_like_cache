# OmCache command reference

Send one RESP2 array of bulk strings per request. Database 0 only. Commands and option names ignore ASCII case. Keys and values are bytes. Key length is limited to 16 KiB. The engine limits a string or the aggregate payload of one collection to 1 MiB, a collection to 16,384 elements and repeated-value reads (MGET, HMGET) to 4 MiB before framing. Unknown commands and unsupported forms fail. This reference describes the engine. The Studio console has narrower permissions in [docs/API.md](docs/API.md).

| Family | Available forms |
| --- | --- |
| Connection | PING [message], ECHO message, SELECT 0, TIME, INFO (memory and keyspace subset), DBSIZE. The network server also handles QUIT. |
| Writes | SET key value [NX or XX] [GET] [EX seconds, PX ms, EXAT seconds, PXAT ms or KEEPTTL], SETNX, SETEX, PSETEX, GETSET, MSET, APPEND, SETRANGE |
| Reads | GET, GETDEL, GETEX key [EX seconds, PX ms, EXAT seconds, PXAT ms or PERSIST], MGET, STRLEN, GETRANGE |
| Numbers and bits | INCR, DECR, INCRBY, DECRBY, INCRBYFLOAT, GETBIT, SETBIT, BITCOUNT key |
| Keys | DEL, UNLINK (synchronous), EXISTS, TOUCH, TYPE, RENAME, RENAMENX, COPY source destination [REPLACE], SCAN cursor [MATCH glob] [COUNT n] [TYPE type] |
| Time | EXPIRE, PEXPIRE, EXPIREAT, PEXPIREAT (one numeric argument after key), TTL, PTTL, PERSIST, EXPIRETIME, PEXPIRETIME |
| Lists | LPUSH, RPUSH, LPOP key, RPOP key, LLEN, LINDEX, LRANGE, LSET, LTRIM, LREM |
| Hashes | HSET, HDEL, HGET, HGETALL, HMGET, HEXISTS, HLEN, HKEYS, HVALS, HINCRBY |
| Sets | SADD, SREM, SMEMBERS, SISMEMBER, SCARD, SPOP key, SRANDMEMBER key |
| Sorted sets | ZADD key score member [score member ...], ZREM, ZRANGE and ZREVRANGE key start stop [WITHSCORES], ZSCORE, ZRANK, ZCARD, ZCOUNT key min max (inclusive finite bounds), ZINCRBY, ZPOPMIN key, ZPOPMAX key |
| Diagnostics | OM.EXPLAIN key returns alternating labels and metadata. Frequency counts writes and successful string reads or touches. The policy field names the configured eviction strategy. |

## Operational details

- Start SCAN with 0. Send the returned cursor until 0, even on empty pages. Each call visits at most 512 candidates and returns up to 1 MiB of key bytes. Glob supports star, question mark, ranges, negated ranges and backslash escape. A 4 million step budget bounds backtracking. SCAN is a live traversal, never a consistent snapshot.
- TTL and PTTL return -2 for absent and -1 for persistent keys. Deadlines are absolute Unix milliseconds. Reads check expiry immediately. The active sweep processes up to 512 due entries per tick so DBSIZE and sampled counts can temporarily include unswept entries. A replacement removes the previous deadline. SET clears expiry unless requested otherwise.
- Integer writes check signed 64-bit overflow. Scores and float increments use bounded decimal arithmetic. Rounding, scientific notation and exceptional values can differ from Redis.
- The primary index uses a randomized polynomial byte hash and separate chaining. Each mutation migrates at most four old buckets during growth. Expected lookup is constant after hashing, worst case linear in a collision chain. Ordered insertion IDs support cursor seeks without a full walk. Balanced trees index deadlines and IDs, adding logarithmic write cost. Payload bytes include keys and values. Estimated bytes add heuristic object charges and differ from measured JVM heap.
- noeviction refuses writes over budget. fifo, random, allkeys-lru and allkeys-lfu consider at most the oldest 4,096 eligible keys, volatile-ttl the nearest 4,096 eligible deadlines. A write can be refused even if a larger search would find space. Multi-key writes validate before eviction.
- Collections use insertion-ordered maps with copy-on-write validation. Lists use synthetic positions and are rebuilt after edits. Sorted sets sort on rank/range/pop with unsigned byte tie breaks. These baseline operations use linear temporary space and linear time in collection size, or O(n log n) time for sorting, plus payload copying. Heavy collection operations run on the owner thread.
- Snapshot records retain absolute deadlines and type data, excluding transient metrics and diagnostics. Recovery requires a fresh target and sufficient memory. A failed restore must discard its partial target.

## Network sessions

- AUTH password and AUTH default password require --auth. Prefer the CLI environment option. Three failed authentications close a connection. SAVE synchronously creates a snapshot when --data is configured. It also rotates an enabled journal.
- WATCH observes up to 64 keys of up to 1024 bytes each. MULTI queues up to eight commands or 128 KiB of charged input per connection. EXEC runs them together on the owner. A watched mutation, deletion or observed expiry returns a null array. Queue errors abort EXEC. Runtime errors stay in the reply array and other commands still run. DISCARD clears the queue and watches. UNWATCH works outside MULTI.
- The transaction allowlist is PING, GET, TYPE, INCR, DECR, PTTL, TTL, PERSIST, STRLEN, ECHO, SET, INCRBY, DECRBY, APPEND, EXPIRE, PEXPIRE, SETNX, DEL, EXISTS and MSET. SET options are evaluated at execution.
- RESP2 streaming clients can issue SUBSCRIBE, PSUBSCRIBE, UNSUBSCRIBE and PUNSUBSCRIBE with one explicit channel or pattern per command. Each connection has 32 slots and each name is limited to 256 bytes. PUBLISH accepts 64 KiB messages. PUBSUB NUMSUB accepts one channel. Exact and pattern matches produce separate frames. Subscribed sockets accept subscription changes, PING and QUIT. Delivery is ephemeral. Slow subscribers can be disconnected. Use a streaming client for subscriptions. The CLI reads one response per request.

## OmCache extensions

```text
OM.LIMIT checkout:client7 TOKEN 10 60000
OM.TRACK cart:7 ON
SET cart:7 first
SET cart:7 second
OM.HISTORY cart:7
OM.TRACK cart:7 OFF
```

OM.LIMIT consumes one unit and returns allowed (0 or 1), remaining whole requests and retry delay in milliseconds. Choose FIXED for a window starting with first use, SLIDING for timestamps in a rolling interval, TOKEN for continuous refill or LEAKY for equivalent non-queuing bucket admission. Capacity is 1–4096 and window is 1–86400000 ms. State expires when no longer needed, follows normal eviction and persistence and shares the keyspace. Configuration is fixed until removal. Do not rely on evictable state as a security control.

OM.TRACK ON explicitly opts a key into **volatile raw value history**. At most 16 keys, 16 revisions per key and 16 KiB per recorded string. OM.HISTORY lists newest first as version, epoch milliseconds, type and recorded length. A length of -1 means metadata only. OM.GETAT key milliseconds returns the latest observed string at or before that time, or null for a recorded deletion. OM.RESTOREVERSION key version replaces the value with a retained string, preserving the current TTL if present. A missing key is recreated persistent. This command overwrites current data. OM.TRACK OFF drops the selected history. Revisions can outlive keys until disabled, displaced or restarted. Expiration timestamps record when the engine noticed removal. Never opt sensitive keys into tracking.

# Configuration

Use `run.cmd --config config\development.properties` or `./run.sh --config config/development.properties`. Put --config first, followed by overrides. The root omcache.properties is an explicit example. No file is implicitly loaded. The dashboard and low-memory convenience scripts supply their own flags first, so use run for file-based configuration.

| Property and flag | Default | Meaning |
| --- | --- | --- |
| port | 6380 | TCP port 1–65535 |
| http | 8090 | Distinct port for Studio if enabled |
| dashboard | false | Serve bundled browser assets and API |
| diagnostics | false | Retain recent key loss metadata and redacted slow timings |
| memory | 64 | Estimated dataset budget in MiB, at most half JVM heap |
| clients | 128 | Maximum concurrent RESP sessions, from 1 to 1024 |
| policy | noeviction | noeviction, fifo, random, allkeys-lru, allkeys-lfu, volatile-ttl |
| data | absent | Private local snapshot directory |
| aof | false | Force journal commits, requires data |
| auth | false | Require default-user password from OMCACHE_PASSWORD |

In properties files use true and false. On the command line use boolean flags by name alone, such as --auth. Unknown properties and unsafe host overrides fail. No remote listener is available. CLI --host applies to outbound connections only.

Profiles in config include development with diagnostics and Studio, low-memory, balanced, high-performance and durable-local. The latter requires a private password and enables synchronous durability. The performance profile is an unbenchmarked sizing example. There is no validated production profile.

For an 8 GB laptop, start with `run-low-memory.cmd --dashboard --diagnostics`. Its JVM heap ceiling is 192 MiB and dataset budget is 32 MiB. Typical launchers use 384 MiB heap. Memory accounting is approximate and excludes response buffers, history, browser, native allocations and the JVM. Leave headroom when changing limits.

The launchers use a private-directory control file named .omcache-PORT.run. After an unclean termination verify the recorded process is gone before moving a stale file aside. The server never accepts a socket shutdown command.

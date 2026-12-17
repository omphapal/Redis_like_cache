# Persistence and recovery

Use a private local directory on a filesystem supporting file locks and atomic replacement. The default in-memory server writes no data files. Disk contents include plaintext keys and values. Restrict filesystem permissions and protect backups.

| Options | What survives a restart |
| --- | --- |
| `--data data` | Last successful synchronous `SAVE`. Closing the server does not trigger a save. |
| `--data data --aof` | Snapshot and every complete subsequent journal batch. Each changed batch is forced to disk before the server acknowledges it. `SAVE` starts a new generation. |

Adding `--aof` upgrades a snapshot-only directory. Restart an upgraded directory with the same flag. A second process cannot open the same data directory while the lock is held. Do not remove the lock file.

## Windows CMD example

From the extracted runtime folder, use this direct JAR launch.

```cmd
java -jar dist\omcache-server.jar --data data --aof
```

In another terminal, use the CLI to enter `SET test:recovery first`, `SAVE`, and `SET test:recovery second`. Stop the server with Ctrl+C, run the same launch command and verify that `GET test:recovery` returns `second`. In snapshot-only mode the expected value is `first`. Use separate fresh directories for these two checks.

## Backup and restore

1. Run `SAVE`, check for success and stop the server. Copy the entire data directory together. Never mix files from different backups.
2. Restore to a new, private directory. Keep the original untouched. Start with the same persistence flags and sufficient memory. Use a different port when validating alongside another database.
3. Check known keys, types and deadlines. Absolute millisecond deadlines continue during downtime. Versions, access counters, diagnostic history and eviction ordering can change across restart.
4. A short last journal header or payload is truncated to the last complete batch during recovery. An incomplete transaction therefore loses all changes in that batch. A bad checksum, invalid frame, absent required log or mismatched generation stops startup. Preserve the damaged directory and recover a known-good backup. Investigate disk space and I/O errors before restarting. Do not assume an unacknowledged write failed. Check state before retrying it.

## Format and limits

Version 1 uses big-endian fields. The snapshot contains an OMS version header, a 16-byte generation identifier, a count and binary records, then CRC32C. A zero generation denotes snapshot-only mode. The matching `journal-<generation>.aof` begins with an OMA version header and the same identifier. Each frame carries a 32-bit payload length and its complement, a key count, tombstones for all changed keys, their final images and a payload CRC32C. Releasing overwritten entries first avoids transient over-allocation during recovery. The journal records results, so replay never re-executes a command. This is a custom format, incompatible with Redis RDB and AOF.

A checkpoint forces the temporary snapshot and fresh journal before atomically replacing `snapshot.omc`. The old log is retired after replacement. Interrupted saves may leave unused files. The server only follows the referenced generation. Normal Unix filesystems also receive a directory sync. Windows has no portable Java directory fsync. Power-loss guarantees depend on the filesystem, OS and hardware. CRCs detect accidental corruption, not malicious changes or loss of complete trailing records. Use trusted files only.

Snapshot and fsync operations block the owner thread. Checkpoint regularly to limit log growth. A very large batch must fit below 2 GiB encoded and within available heap. Use the same or larger memory budget for recovery. Background snapshots, periodic sync policies and automated backup rotation remain outside this implementation.

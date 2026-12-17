# Remaining acceptance gates

1. Run the included Windows CI and a native Windows 11 test on an 8 GB laptop. Exercise rename, force and lock behavior on NTFS, simultaneous slow readers, disk full and repeated power loss in private test directories.
2. Extend compatibility tests for collection options and transaction errors. Add protocol negotiation and RESP3 in a separate codec. Introduce blocking operations only after cancellation and output-order tests.
3. Profile allocation and compare single-owner execution to partitioned shards and off-heap prototypes. Require randomized cross-shard atomicity and jcstress checks before enabling concurrency. Add background snapshots and AOF modes with explicit data-loss tests.
4. Extend streaming, namespace quotas, secondary data structures and client support. Require server-side version checks, diff and explicit TTL handling before browser edits. Keep remote networking disabled pending TLS, user roles, ACLs and audit review.
5. Build replication, offsets and partial resynchronization first. Test interruptions and replica promotion before cluster membership, migration, quorum fencing and failover. No multi-node guarantees apply today.

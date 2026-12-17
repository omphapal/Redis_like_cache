package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JournalTest {
  @TempDir Path dir;
  final AtomicLong clock = new AtomicLong(1000);
  Engine db;

  Journal open(boolean aof) throws IOException {
    db = new Engine(4L << 20, "noeviction", false, clock::get);
    var j = new Journal(dir, db, aof);
    db.onChange = j::changed;
    return j;
  }

  Object op(String... args) {
    var v = db.execute(Arrays.stream(args).map(s -> s.getBytes(UTF_8)).toArray(byte[][]::new));
    assertFalse(v instanceof Resp.Error, String.valueOf(v));
    return v;
  }

  void value(String expected, String... args) {
    assertArrayEquals(expected.getBytes(UTF_8), (byte[]) op(args));
  }

  Path log() throws IOException {
    try (var entries = Files.newDirectoryStream(dir, "journal-*.aof")) {
      return entries.iterator().next();
    }
  }

  @Test
  void snapshotOnlyAndExpiry() throws Exception {
    try (var j = open(false)) {
      op("SET", "k", "abc");
      op("SET", "gone", "v", "PX", "50");
      op("LPUSH", "list", "one", "two");
      op("HSET", "hash", "field", "value");
      j.save();
      op("SET", "k", "later");
      j.flush();
    }
    clock.addAndGet(100);
    try (var ignored = open(false)) {
      value("abc", "GET", "k");
      assertNull(op("GET", "gone"));
      value("two", "LINDEX", "list", "0");
      value("value", "HGET", "hash", "field");
    }
    try (var ignored = open(true)) {
      value("abc", "GET", "k");
    }
    assertThrows(IOException.class, () -> open(false));
  }

  @Test
  void checkpointAndLogReplay() throws Exception {
    try (var j = open(true)) {
      op("SET", "gone", "a");
      op("SET", "old", "b");
      j.flush();
      var first = log();
      j.save();
      assertFalse(Files.exists(first));
      op("DEL", "gone");
      op("SET", "old", "new");
      op("INCR", "count");
      op("INCR", "count");
      j.flush();
      op("SET", "temporary", "value", "PX", "10");
      j.flush();
      op("SET", "big", "x".repeat(80000));
      j.flush();
    }
    clock.addAndGet(11);
    try (var j = open(true)) {
      assertNull(op("GET", "gone"));
      assertNull(op("GET", "temporary"));
      value("new", "GET", "old");
      value("2", "GET", "count");
      assertEquals(80000L, op("STRLEN", "big"));
      j.save();
    }
    try (var ignored = open(true)) {
      value("2", "GET", "count");
    }
  }

  @Test
  void partialBatchNeverApplied() throws Exception {
    long before;
    try (var j = open(true)) {
      op("SET", "prior", "yes");
      j.flush();
      before = Files.size(log());
      op("SET", "first", "1");
      op("SET", "second", "2");
      j.flush();
    }
    try (var out = new RandomAccessFile(log().toFile(), "rw")) {
      out.setLength(out.length() - 3);
    }
    try (var j = open(true)) {
      assertEquals(before, Files.size(log()));
      value("yes", "GET", "prior");
      assertEquals(0L, op("EXISTS", "first", "second"));
      op("SET", "later", "ok");
      j.flush();
    }
    try (var ignored = open(true)) {
      value("ok", "GET", "later");
    }
  }

  void corrupt(Path file) throws IOException {
    byte[] data = Files.readAllBytes(file);
    data[data.length - 1] ^= 1;
    Files.write(file, data);
  }

  @Test
  void damagedSnapshotRefused() throws Exception {
    try (var j = open(false)) {
      op("SET", "k", "v");
      j.save();
    }
    corrupt(dir.resolve("snapshot.omc"));
    assertThrows(IOException.class, () -> open(false));
  }

  @Test
  void damagedLogRefused() throws Exception {
    try (var j = open(true)) {
      op("SET", "k", "v");
      j.flush();
    }
    corrupt(log());
    assertThrows(IOException.class, () -> open(true));
    Files.delete(log());
    assertThrows(IOException.class, () -> open(true));
  }

  @Test
  void exclusiveLock() throws Exception {
    try (var ignored = open(false)) {
      assertThrows(IOException.class, () -> open(false));
    }
    try (var j = open(false)) {
      j.save();
    }
  }
}

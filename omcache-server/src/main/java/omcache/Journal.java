package omcache;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Single-owner, synchronous persistence. A snapshot names its exact continuation log. */
final class Journal implements AutoCloseable {
  private static final int SNAP = 0x4f4d5301, LOG = 0x4f4d4101;
  private static final UUID NONE = new UUID(0, 0);
  private final Path dir, snapshot;
  private final Engine db;
  private final boolean aof;
  private final FileChannel lockChannel;
  // Closing a second channel to a POSIX lock file can release the first
  // channel's lock. Refuse same-JVM duplicates before opening the file.
  private static final Set<Path> ACTIVE = java.util.concurrent.ConcurrentHashMap.newKeySet();
  private boolean closed;
  private final Set<Binary> dirty = new LinkedHashSet<>();
  private FileChannel log;
  private UUID generation = NONE;
  private boolean failed;

  Journal(Path dir, Engine db, boolean aof) throws IOException {
    this.dir = Files.createDirectories(dir).toRealPath();
    this.snapshot = this.dir.resolve("snapshot.omc");
    this.db = db;
    this.aof = aof;
    if (!ACTIVE.add(this.dir)) throw new IOException("Data directory in use");
    try {
      lockChannel =
          FileChannel.open(this.dir.resolve(".omcache.lock"), CREATE, WRITE, NOFOLLOW_LINKS);
    } catch (IOException | RuntimeException failure) {
      ACTIVE.remove(this.dir);
      throw failure;
    }
    try {
      if (lockChannel.tryLock() == null) throw new IOException("Data directory in use");
      if (Files.exists(snapshot, NOFOLLOW_LINKS)) {
        readSnapshot();
      } else {
        try (var files = Files.newDirectoryStream(dir, "journal-*.aof")) {
          if (files.iterator().hasNext())
            throw new IOException("Missing snapshot for existing journal");
        }
      }
      if (!generation.equals(NONE)) {
        if (!aof) throw new IOException("Data directory requires --aof");
        log = FileChannel.open(path(generation), READ, WRITE, NOFOLLOW_LINKS);
        recover();
      } else if (aof) save();
    } catch (IOException | RuntimeException problem) {
      try {
        close();
      } catch (IOException suppressed) {
        problem.addSuppressed(suppressed);
      }
      if (problem instanceof IOException io) throw io;
      throw new IOException("Cannot acquire data directory or decode data", problem);
    }
  }

  private Path path(UUID id) {
    return dir.resolve("journal-" + id + ".aof");
  }

  private static void header(DataOutput out, int magic, UUID id) throws IOException {
    out.writeInt(magic);
    out.writeLong(id.getMostSignificantBits());
    out.writeLong(id.getLeastSignificantBits());
  }

  private static UUID header(DataInput in, int magic) throws IOException {
    if (in.readInt() != magic) throw new IOException("Invalid file format or version");
    return new UUID(in.readLong(), in.readLong());
  }

  private void readSnapshot() throws IOException {
    try (var raw = Files.newInputStream(snapshot, NOFOLLOW_LINKS);
        var buf = new BufferedInputStream(raw)) {
      var crc = new CRC32C();
      var in = new DataInputStream(new CheckedInputStream(buf, crc));
      generation = header(in, SNAP);
      db.readSnapshot(in);
      if ((int) crc.getValue() != in.readInt() || in.read() != -1)
        throw new IOException("Snapshot checksum or size mismatch");
    }
  }

  private void recover() throws IOException {
    long size = log.size();
    var crc = new CRC32C();
    class Input extends BufferedInputStream {
      Input() {
        super(Channels.newInputStream(log));
      }

      int availableBuffered() {
        return count - pos;
      }
    }
    var buffer = new Input();
    var in = new DataInputStream(new CheckedInputStream(buffer, crc));
    if (!generation.equals(header(in, LOG))) throw new IOException("Unexpected journal generation");
    long pos = 20;
    while (pos < size) {
      if (size - pos < 8) break;
      int length = in.readInt();
      if (in.readInt() != ~length || length < 4)
        throw new IOException("Invalid journal frame header");
      if (size - pos < 12L + length) break;
      crc.reset();
      int count = in.readInt();
      if (count < 1 || count > length / 10) throw new IOException("Invalid journal entry count");
      for (int pass = 0; pass < 2; pass++) for (int j = 0; j < count; j++) db.readEntry(in);
      long consumed = log.position() - buffer.availableBuffered();
      if (consumed != pos + 8L + length || (int) crc.getValue() != in.readInt())
        throw new IOException("Journal frame checksum or size mismatch");
      pos += 12L + length;
    }
    // Only a short final header or payload is eligible for repair.
    if (pos != size) {
      log.truncate(pos);
      log.force(true);
      System.err.println("OmCache recovered an incomplete journal tail.");
    }
    log.position(pos);
  }

  /** Engine already passes a private copy. Keep only one final image per key. */
  void changed(byte[] key) {
    if (aof) dirty.add(new Binary(key));
  }

  private void batch(DataOutputStream out) throws IOException {
    out.writeInt(dirty.size());
    // Release all replaced entries before installing the final images. This
    // prevents transient OOM when EXEC swaps a large and a small value.
    for (Binary key : dirty) {
      out.writeInt(key.data.length);
      out.write(key.data);
      out.writeUTF("none");
    }
    for (Binary key : dirty) db.writeEntry(key.data, out);
  }

  void flush() throws IOException {
    if (failed) throw new IOException("Journal failed, restart required");
    if (dirty.isEmpty()) return;
    failed = true;
    var count = new DataOutputStream(OutputStream.nullOutputStream());
    batch(count);
    int size = count.size();
    if (size == Integer.MAX_VALUE) throw new IOException("Journal batch too large");
    var crc = new CRC32C();
    var out =
        new DataOutputStream(
            new CheckedOutputStream(new BufferedOutputStream(Channels.newOutputStream(log)), crc));
    out.writeInt(size);
    out.writeInt(~size);
    crc.reset();
    batch(out);
    out.writeInt((int) crc.getValue());
    out.flush();
    log.force(true);
    dirty.clear();
    failed = false;
  }

  private void syncDirectory() throws IOException {
    // Windows does not expose a portable directory fsync via FileChannel.
    if (File.separatorChar == '/') {
      try (var directory = FileChannel.open(dir, READ)) {
        directory.force(true);
      }
    }
  }

  Long size() {
    if (log == null) return null;
    try {
      return log.size();
    } catch (IOException ignored) {
      return null;
    }
  }

  void save() throws IOException {
    flush();
    UUID next = aof ? UUID.randomUUID() : NONE;
    Path temp = Files.createTempFile(dir, ".omcache-", ".tmp");
    FileChannel replacement = null;
    boolean installed = false;
    try {
      try (var file = FileChannel.open(temp, WRITE, NOFOLLOW_LINKS)) {
        var crc = new CRC32C();
        var out =
            new DataOutputStream(
                new CheckedOutputStream(
                    new BufferedOutputStream(Channels.newOutputStream(file)), crc));
        header(out, SNAP, next);
        db.writeSnapshot(out);
        out.writeInt((int) crc.getValue());
        out.flush();
        file.force(true);
      }
      if (aof) {
        replacement = FileChannel.open(path(next), CREATE_NEW, WRITE, READ, NOFOLLOW_LINKS);
        header(new DataOutputStream(Channels.newOutputStream(replacement)), LOG, next);
        replacement.force(true);
        syncDirectory();
      }
      Files.move(
          temp, snapshot, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      installed = true;
      FileChannel previous = log;
      UUID old = generation;
      log = replacement;
      generation = next;
      try (previous) {
        syncDirectory();
      }
      if (previous != null) Files.deleteIfExists(path(old));
    } finally {
      if (!installed) {
        if (replacement != null) {
          replacement.close();
          Files.deleteIfExists(path(next));
        }
        Files.deleteIfExists(temp);
      }
    }
  }

  @Override
  public void close() throws IOException {
    if (closed) return;
    closed = true;
    try (lockChannel) {
      if (log != null) log.close();
    } finally {
      ACTIVE.remove(dir);
    }
  }
}
